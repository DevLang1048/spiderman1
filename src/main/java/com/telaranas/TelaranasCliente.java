package com.telaranas;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Lado cliente: apuntado con la mira y física del columpio. */
public class TelaranasCliente implements ClientModInitializer {
    private static final double ALCANCE = 48;
    private Player dueno;
    private Vec3 ancla;
    private double largo;
    private int espera = 0;
    private boolean modo = false;

    @Override
    public void onInitializeClient() {
        KeyMapping tecla = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.telaranas.modo", InputConstants.Type.KEYBOARD, InputConstants.KEY_Y,
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("telaranas", "main"))));
        UseItemCallback.EVENT.register((p, level, hand) -> usar(p, level, hand));
        UseBlockCallback.EVENT.register((p, level, hand, hit) -> usar(p, level, hand));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.isPaused()) return;
            if (espera > 0) espera--;
            if (mc.player == null) { modo = false; ancla = null; return; }
            while (tecla.consumeClick()) {
                modo = !modo;
                if (!modo && ancla != null) soltar(mc.player);
                ClientPlayNetworking.send(new Hilo(modo ? 2 : 3, 0, 0, 0));
                mc.player.sendOverlayMessage(Component.literal(
                        modo ? "§a🕸 Modo telarañas ACTIVADO" : "§c Modo telarañas DESACTIVADO"));
            }
            if (ancla == null) return;
            Player p = mc.player;
            if (p == null || p != dueno) { ancla = null; return; }
            if (!p.isAlive() || !p.getItemInHand(InteractionHand.MAIN_HAND).is(Items.STRING)
                    || p.position().distanceTo(ancla) > ALCANCE + 16) { soltar(p); return; }
            columpiar(p);
        });
    }

    private InteractionResult usar(Player p, Level level, InteractionHand hand) {
        if (!level.isClientSide() || !modo || hand != InteractionHand.MAIN_HAND || !p.getItemInHand(hand).is(Items.STRING))
            return InteractionResult.PASS;
        if (espera > 0) return InteractionResult.FAIL;
        espera = 6;
        if (ancla != null && p == dueno) { soltar(p); return InteractionResult.SUCCESS; }
        HitResult mira = p.pick(ALCANCE, 1.0f, false);
        if (mira.getType() == HitResult.Type.MISS) return InteractionResult.FAIL;
        dueno = p;
        ancla = mira.getLocation();
        largo = Math.max(3, p.position().distanceTo(ancla) * 0.85);
        if (p.onGround()) p.setDeltaMovement(p.getDeltaMovement().add(0, 0.6, 0));
        ClientPlayNetworking.send(new Hilo(1, ancla.x, ancla.y, ancla.z));
        return InteractionResult.SUCCESS;
    }

    private void soltar(Player p) {
        ancla = null;
        if (!p.onGround()) p.setDeltaMovement(p.getDeltaMovement().scale(1.2).add(0, 0.42, 0));
        ClientPlayNetworking.send(new Hilo(0, 0, 0, 0));
    }

    private void columpiar(Player p) {
        if (p.isShiftKeyDown()) largo = Math.max(2, largo - 0.7);
        Vec3 v = p.getDeltaMovement();
        Vec3 hacia = ancla.subtract(p.position().add(0, 1, 0));
        double dist = hacia.length();
        Vec3 n = hacia.normalize();
        if (dist > largo) {
            double radial = v.dot(n);
            if (radial < 0) v = v.subtract(n.scale(radial));       // la cuerda no se estira
            v = v.add(n.scale(Math.min((dist - largo) * 0.12, 0.45)));
        }
        if (!p.onGround()) {
            Vec3 mirar = p.getLookAngle();
            v = v.add(mirar.x * 0.035, 0, mirar.z * 0.035);        // impulso hacia donde miras
            v = v.multiply(1.06, 1.0, 1.06);                       // compensa la fricción del aire
        }
        if (v.length() > 2.2) v = v.normalize().scale(2.2);
        p.setDeltaMovement(v);
    }
}
