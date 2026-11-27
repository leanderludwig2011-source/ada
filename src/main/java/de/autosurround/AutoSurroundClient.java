package de.autosurround;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Auto-Obsidian-Surround for Minecraft Java 1.21.11 with Fabric.
 *
 * Uses ordinary vanilla MultiPlayerGameMode.useItemOn calls only.
 * No air-place, packet spoof, out-of-reach placement, or anti-cheat bypass.
 *
 * G toggles continuous surround upkeep. Four sides at feet level + roof at y+2.
 * If roof has no supporting face, an optional single side pillar at y+1/y+2 is built.
 * No blocks are placed directly below the player's feet.
 */
public final class AutoSurroundClient implements ClientModInitializer {
    private static final Direction[] SIDES = {
            Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST
    };
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("auto_obsidian_surround", "controls"));
    private final KeyMapping toggle = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            "key.auto_obsidian_surround.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));

    private boolean enabled;
    private BlockPos anchor;
    private BlockPos pending;
    private BlockPos aimed;
    private int pendingTicks;
    private int cooldownTicks;
    private int ticks;
    private int lastNoticeTick = -10000;
    private int slotBefore = -1;
    private Direction pillarSide;
    private final Map<BlockPos, Integer> failedAttempts = new HashMap<>();
    private final Set<BlockPos> skipped = new HashSet<>();
    private final Config config = new Config();

    @Override
    public void onInitializeClient() {
        config.load();
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft mc) {
        ticks++;
        while (toggle.consumeClick()) {
            enabled = !enabled;
            reset(mc);
            if (mc.player != null) message(mc, enabled ? "Surround AN (G zum Ausschalten)" : "Surround AUS", true);
        }
        if (!enabled || mc.level == null || mc.player == null || mc.gameMode == null || mc.screen != null) return;

        LocalPlayer player = mc.player;
        BlockPos current = player.blockPosition();
        if (!current.equals(anchor)) {
            anchor = current.immutable();
            clearPending();
            aimed = null;
            failedAttempts.clear();
            skipped.clear();
            pillarSide = null;
            cooldownTicks = 0;
        }

        if (pending != null) {
            if (mc.level.getBlockState(pending).is(Blocks.OBSIDIAN)) {
                clearPending();
                cooldownTicks = config.placeDelayTicks;
            } else if (++pendingTicks >= config.confirmTimeoutTicks) {
                int attempts = failedAttempts.merge(pending, 1, Integer::sum);
                if (attempts > config.maxRetries) {
                    skipped.add(pending);
                    notice(mc, "Server hat Platzierung nicht bestätigt: " + pending.toShortString());
                }
                clearPending();
                cooldownTicks = config.retryDelayTicks;
            }
            return; // exactly one outstanding placement; do not flood the server
        }
        if (cooldownTicks-- > 0) return;
        cooldownTicks = 0;

        int obsidianSlot = findObsidian(player);
        if (obsidianSlot < 0) {
            notice(mc, "Kein Obsidian in der Hotbar (1–9)");
            return;
        }

        // 1. Four blocks around the feet, never directly under the player.
        for (Direction side : SIDES) {
            BlockPos target = anchor.relative(side);
            if (isMissing(mc, target)) {
                if (place(mc, player, target, obsidianSlot)) return;
            }
        }

        // 2. Roof at y+2. This may need a temporary/permanent support pillar.
        if (config.roofEnabled) {
            BlockPos roof = anchor.above(2);
            if (isMissing(mc, roof)) {
                if (place(mc, player, roof, obsidianSlot)) return;
                if (config.buildRoofSupport) {
                    if (pillarSide == null) pillarSide = bestPillarSide(mc, player);
                    if (pillarSide != null) {
                        BlockPos foot = anchor.relative(pillarSide);
                        // First build side wall at head level, then at roof level.
                        BlockPos middle = foot.above();
                        BlockPos upper = foot.above(2);
                        if (isMissing(mc, middle) && place(mc, player, middle, obsidianSlot)) return;
                        if (isMissing(mc, upper) && place(mc, player, upper, obsidianSlot)) return;
                        // If this pillar cannot progress, try a different one later.
                        if (skipped.contains(middle) || skipped.contains(upper)) pillarSide = null;
                    }
                }
            }
        }
        boolean allSidesOccupied = true;
        for (Direction side : SIDES) {
            if (isMissing(mc, anchor.relative(side))) allSidesOccupied = false;
        }
        if (!allSidesOccupied || (config.roofEnabled && isMissing(mc, anchor.above(2)))) {
            notice(mc, "Warte auf geeignete sichtbare Stützfläche oder freie Position");
        }
        cooldownTicks = Math.max(config.placeDelayTicks, 8);
    }

    private boolean isMissing(Minecraft mc, BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        return !state.is(Blocks.OBSIDIAN) && state.canBeReplaced() && !skipped.contains(pos);
    }

    private boolean place(Minecraft mc, LocalPlayer player, BlockPos target, int obsidianSlot) {
        if (!isMissing(mc, target)) return false;
        if (player.getBoundingBox().intersects(new AABB(target))) return false;
        if (!mc.level.getEntities(player, new AABB(target), e -> e.isAlive() && e.isPickable()).isEmpty()) return false;

        BlockHitResult hit = findLegalFace(mc, player, target);
        if (hit == null) return false;
        if (player.getInventory().getSelectedSlot() != obsidianSlot) {
            if (!config.autoSwitch) return false;
            if (slotBefore < 0) slotBefore = player.getInventory().getSelectedSlot();
            player.getInventory().setSelectedSlot(obsidianSlot);
            cooldownTicks = 1; // allow vanilla hotbar sync before placing
            return true;
        }
        if (config.rotateToFace && !target.equals(aimed)) {
            lookAt(player, hit.getLocation());
            aimed = target.immutable();
            cooldownTicks = 1; // allow vanilla movement update to send the facing direction first
            return true;
        }
        aimed = null;
        // Ordinary block interaction. Server may still reject; wait for world state.
        mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        player.swing(InteractionHand.MAIN_HAND);
        pending = target.immutable();
        pendingTicks = 0;
        return true;
    }

    /** Reach, solid clickable face, and camera raycast must all match. */
    private BlockHitResult findLegalFace(Minecraft mc, LocalPlayer player, BlockPos target) {
        Vec3 eye = player.getEyePosition();
        double reach = Math.max(0, Math.min(config.maxReach, player.getBlockInteractionRange() - 0.15));
        if (reach < 1) return null;
        List<BlockHitResult> faces = new ArrayList<>();
        for (Direction towardSupport : Direction.values()) {
            BlockPos support = target.relative(towardSupport);
            BlockState supportState = mc.level.getBlockState(support);
            Direction face = towardSupport.getOpposite();
            if (supportState.isAir() || !supportState.isFaceSturdy(mc.level, support, face)) continue;
            Vec3 point = Vec3.atCenterOf(support).add(
                    0.5 * face.getStepX(), 0.5 * face.getStepY(), 0.5 * face.getStepZ());
            if (eye.distanceToSqr(point) > reach * reach) continue;
            BlockHitResult trace = mc.level.clip(new ClipContext(
                    eye, point, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (trace.getType() != HitResult.Type.BLOCK) continue;
            if (!trace.getBlockPos().equals(support) || trace.getDirection() != face) continue;
            faces.add(new BlockHitResult(point, face, support, false));
        }
        return faces.stream().min(Comparator.comparingDouble(h -> eye.distanceToSqr(h.getLocation()))).orElse(null);
    }

    private Direction bestPillarSide(Minecraft mc, LocalPlayer player) {
        Direction best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Direction dir : SIDES) {
            BlockPos foot = anchor.relative(dir);
            BlockPos middle = foot.above();
            BlockPos upper = foot.above(2);
            if (skipped.contains(middle) || skipped.contains(upper)) continue;
            // A preexisting solid block is a valid support; never overwrite it.
            if (isMissing(mc, middle) && findLegalFace(mc, player, middle) == null) continue;
            double distance = player.getEyePosition().distanceToSqr(Vec3.atCenterOf(upper));
            if (distance < bestDistance) { bestDistance = distance; best = dir; }
        }
        return best;
    }

    private static void lookAt(LocalPlayer player, Vec3 point) {
        Vec3 delta = point.subtract(player.getEyePosition());
        double flat = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        player.setYRot((float) Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90f);
        player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, flat)));
    }

    private static int findObsidian(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getItem(i).is(Items.OBSIDIAN)) return i;
        }
        return -1;
    }

    private void reset(Minecraft mc) {
        anchor = null;
        clearPending();
        aimed = null;
        failedAttempts.clear();
        skipped.clear();
        pillarSide = null;
        cooldownTicks = 0;
        if (!enabled && slotBefore >= 0 && mc.player != null && config.restoreSlot) {
            mc.player.getInventory().setSelectedSlot(slotBefore);
        }
        slotBefore = -1;
    }

    private void clearPending() { pending = null; pendingTicks = 0; }

    private void message(Minecraft mc, String text, boolean actionbar) {
        if (mc.player != null) mc.player.displayClientMessage(Component.literal("[Surround] " + text), actionbar);
    }

    private void notice(Minecraft mc, String text) {
        if (ticks - lastNoticeTick < 80) return;
        lastNoticeTick = ticks;
        if (config.debugMessages) message(mc, text, true);
    }

    private static final class Config {
        private final Path file = FabricLoader.getInstance().getConfigDir().resolve("auto-obsidian-surround.properties");
        private int placeDelayTicks = 2;
        private int confirmTimeoutTicks = 12;
        private int retryDelayTicks = 5;
        private int maxRetries = 2;
        private double maxReach = 4.25;
        private boolean roofEnabled = true;
        private boolean buildRoofSupport = true;
        private boolean autoSwitch = true;
        private boolean restoreSlot = true;
        private boolean rotateToFace = true;
        private boolean debugMessages = true;

        void load() {
            Properties data = new Properties();
            if (Files.exists(file)) {
                try (InputStream input = Files.newInputStream(file)) { data.load(input); }
                catch (IOException ignored) { }
            }
            placeDelayTicks = integer(data, "placeDelayTicks", placeDelayTicks, 0, 20);
            confirmTimeoutTicks = integer(data, "confirmTimeoutTicks", confirmTimeoutTicks, 3, 60);
            retryDelayTicks = integer(data, "retryDelayTicks", retryDelayTicks, 1, 40);
            maxRetries = integer(data, "maxRetries", maxRetries, 0, 10);
            maxReach = decimal(data, "maxReach", maxReach, 2.0, 4.5);
            roofEnabled = bool(data, "roofEnabled", roofEnabled);
            buildRoofSupport = bool(data, "buildRoofSupport", buildRoofSupport);
            autoSwitch = bool(data, "autoSwitch", autoSwitch);
            restoreSlot = bool(data, "restoreSlot", restoreSlot);
            rotateToFace = bool(data, "rotateToFace", rotateToFace);
            debugMessages = bool(data, "debugMessages", debugMessages);

            data.setProperty("placeDelayTicks", String.valueOf(placeDelayTicks));
            data.setProperty("confirmTimeoutTicks", String.valueOf(confirmTimeoutTicks));
            data.setProperty("retryDelayTicks", String.valueOf(retryDelayTicks));
            data.setProperty("maxRetries", String.valueOf(maxRetries));
            data.setProperty("maxReach", String.valueOf(maxReach));
            data.setProperty("roofEnabled", String.valueOf(roofEnabled));
            data.setProperty("buildRoofSupport", String.valueOf(buildRoofSupport));
            data.setProperty("autoSwitch", String.valueOf(autoSwitch));
            data.setProperty("restoreSlot", String.valueOf(restoreSlot));
            data.setProperty("rotateToFace", String.valueOf(rotateToFace));
            data.setProperty("debugMessages", String.valueOf(debugMessages));
            try {
                Files.createDirectories(file.getParent());
                try (OutputStream output = Files.newOutputStream(file)) {
                    data.store(output, "Auto Obsidian Surround 1.21.11 config (restart to reload)");
                }
            } catch (IOException ignored) { }
        }

        private static int integer(Properties p, String k, int fallback, int min, int max) {
            try { return Math.max(min, Math.min(max, Integer.parseInt(p.getProperty(k, String.valueOf(fallback))))); }
            catch (NumberFormatException e) { return fallback; }
        }
        private static double decimal(Properties p, String k, double fallback, double min, double max) {
            try { return Math.max(min, Math.min(max, Double.parseDouble(p.getProperty(k, String.valueOf(fallback))))); }
            catch (NumberFormatException e) { return fallback; }
        }
        private static boolean bool(Properties p, String k, boolean fallback) {
            return Boolean.parseBoolean(p.getProperty(k, String.valueOf(fallback)));
        }
    }
}
