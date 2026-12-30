package com.telaranas;

import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Lado servidor: dibuja y anima la telaraña (todos la ven) y evita el daño de caída. */
public class Telaranas implements ModInitializer {
    private static class Web {
        String id; ServerLevel level; Vec3 ancla, mano, ultima;
        int edad = 0, soltando = -1;
    }
    private final Map<UUID, Web> webs = new HashMap<>();
    private final Set<UUID> protegidos = new HashSet<>();
    private int contador = 0;
    private final Set<UUID> activos = new HashSet<>();

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.serverboundPlay().register(Hilo.TYPE, Hilo.CODEC);
        // Evita que el hilo se coloque como cuerda trampa
        UseItemCallback.EVENT.register((p, level, hand) ->
                !level.isClientSide() && activos.contains(p.getUUID()) && hand == InteractionHand.MAIN_HAND && p.getItemInHand(hand).is(Items.STRING)
                        ? InteractionResult.SUCCESS : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((p, level, hand, hit) ->
                !level.isClientSide() && activos.contains(p.getUUID()) && hand == InteractionHand.MAIN_HAND && p.getItemInHand(hand).is(Items.STRING)
                        ? InteractionResult.SUCCESS : InteractionResult.PASS);

        ServerPlayNetworking.registerGlobalReceiver(Hilo.TYPE, (msg, ctx) -> recibir(ctx.player(), msg));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            webs.clear(); protegidos.clear(); activos.clear();
            cmd(server, server.overworld(), "kill @e[tag=telarana]");
        });
    }

    private void recibir(ServerPlayer p, Hilo msg) {
        if (msg.tipo() == 2) { activos.add(p.getUUID()); return; }
        if (msg.tipo() == 3) activos.remove(p.getUUID());
        Web vieja = webs.get(p.getUUID());
        if (msg.tipo() != 1) {
            if (vieja != null && vieja.soltando < 0) {
                vieja.soltando = 0;
                sonido(vieja, "minecraft:entity.fishing_bobber.retrieve", p.position(), 1.3);
            }
            return;
        }
        Vec3 ancla = new Vec3(msg.x(), msg.y(), msg.z());
        if (!activos.contains(p.getUUID()) || !p.getItemInHand(InteractionHand.MAIN_HAND).is(Items.STRING) || p.position().distanceTo(ancla) > 70) return;
        if (vieja != null) borrar(vieja);
        Web w = new Web();
        w.id = "tw" + (contador++);
        w.level = (ServerLevel) p.level();
        w.ancla = ancla;
        w.ultima = p.position();
        w.mano = mano(p, Vec3.ZERO);
        webs.put(p.getUUID(), w);
        protegidos.add(p.getUUID());
        crear(w, w.id + "h", w.mano, "minecraft:white_concrete");
        crear(w, w.id + "n", ancla, "minecraft:cobweb");
        sonido(w, "minecraft:entity.fishing_bobber.throw", w.mano, 1.6);
    }

    private void tick(MinecraftServer server) {
        activos.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        Iterator<Map.Entry<UUID, Web>> it = webs.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            Web w = e.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || p.level() != w.level || !p.isAlive()) { borrar(w); it.remove(); continue; }
            w.edad++;
            Vec3 vel = p.position().subtract(w.ultima);
            w.ultima = p.position();
            if (w.soltando < 0) {
                w.mano = mano(p, vel);
                // Animación de disparo: el hilo sale de la mano hacia el ancla en 4 ticks
                double f = Math.min(1.0, w.edad / 4.0);
                hilo(w, w.mano, w.mano.lerp(w.ancla, f), 0.06);
                nudo(w, f < 1 ? 0.3 : Math.min(1.4, 0.3 + (w.edad - 4) * 0.45));
                if (w.edad == 4) {
                    particulas(w, "minecraft:block{block_state:\"minecraft:cobweb\"}", w.ancla, 0.3, 30);
                    sonido(w, "minecraft:block.cobweb.place", w.ancla, 1.0);
                }
                if (vel.length() > 0.8) particulas(w, "minecraft:cloud", p.position().add(0, 1, 0), 0.2, 2);
            } else {
                // Animación de soltar: el hilo se recoge hacia el ancla y se adelgaza
                double f = ++w.soltando / 6.0;
                if (f >= 1) { particulas(w, "minecraft:poof", w.ancla, 0.2, 8); borrar(w); it.remove(); continue; }
                hilo(w, w.mano.lerp(w.ancla, f), w.ancla, 0.06 * (1 - f));
                nudo(w, 1.4 * (1 - f));
            }
        }
        // Sin daño de caída hasta tocar suelo o agua
        protegidos.removeIf(id -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) return true;
            p.resetFallDistance();
            return !webs.containsKey(id) && (p.onGround() || p.isInWater());
        });
    }

    private static Vec3 mano(ServerPlayer p, Vec3 vel) {
        double yaw = Math.toRadians(p.getYRot());
        Vec3 derecha = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        return p.getEyePosition().add(derecha.scale(0.35)).add(0, -0.4, 0)
                .add(p.getLookAngle().scale(0.4)).add(vel.scale(1.5));
    }

    private void crear(Web w, String tag, Vec3 pos, String bloque) {
        cmd(w.level.getServer(), w.level, String.format(Locale.ROOT,
                "summon minecraft:block_display %.3f %.3f %.3f {Tags:[\"telarana\",\"%s\"],block_state:\"%s\","
                        + "teleport_duration:1,brightness:{sky:15,block:15},transformation:{translation:[0f,0f,0f],"
                        + "left_rotation:[0f,0f,0f,1f],scale:[0f,0f,0f],right_rotation:[0f,0f,0f,1f]}}",
                pos.x, pos.y, pos.z, tag, bloque));
    }

    private void hilo(Web w, Vec3 a, Vec3 b, double grosor) {
        Vector3f dir = new Vector3f((float) (b.x - a.x), (float) (b.y - a.y), (float) (b.z - a.z));
        float largo = dir.length();
        if (largo < 0.01f) return;
        Quaternionf q = new Quaternionf().rotationTo(new Vector3f(0, 0, 1), dir.normalize());
        float g = (float) grosor;
        Vector3f t = q.transform(new Vector3f(-g / 2, -g / 2, 0));
        transformar(w, w.id + "h", a, t, q, g, g, largo);
    }

    private void nudo(Web w, double s) {
        float f = (float) s;
        transformar(w, w.id + "n", w.ancla, new Vector3f(-f / 2, -f / 2, -f / 2), new Quaternionf(), f, f, f);
    }

    private void transformar(Web w, String tag, Vec3 pos, Vector3f t, Quaternionf q, float sx, float sy, float sz) {
        String sel = "@e[type=minecraft:block_display,tag=" + tag + ",limit=1]";
        cmd(w.level.getServer(), w.level, String.format(Locale.ROOT,
                "tp %s %.3f %.3f %.3f", sel, pos.x, pos.y, pos.z));
        cmd(w.level.getServer(), w.level, String.format(Locale.ROOT,
                "data merge entity %s {start_interpolation:0,interpolation_duration:1,transformation:{"
                        + "translation:[%.4ff,%.4ff,%.4ff],left_rotation:[%.5ff,%.5ff,%.5ff,%.5ff],"
                        + "scale:[%.4ff,%.4ff,%.4ff],right_rotation:[0f,0f,0f,1f]}}",
                sel, t.x, t.y, t.z, q.x, q.y, q.z, q.w, sx, sy, sz));
    }

    private void borrar(Web w) {
        cmd(w.level.getServer(), w.level, "kill @e[tag=" + w.id + "h]");
        cmd(w.level.getServer(), w.level, "kill @e[tag=" + w.id + "n]");
    }

    private void sonido(Web w, String id, Vec3 p, double tono) {
        cmd(w.level.getServer(), w.level, String.format(Locale.ROOT,
                "playsound %s player @a %.2f %.2f %.2f 1 %.2f", id, p.x, p.y, p.z, tono));
    }

    private void particulas(Web w, String tipo, Vec3 p, double radio, int n) {
        cmd(w.level.getServer(), w.level, String.format(Locale.ROOT,
                "particle %s %.2f %.2f %.2f %.2f %.2f %.2f 0.05 %d", tipo, p.x, p.y, p.z, radio, radio, radio, n));
    }

    private static void cmd(MinecraftServer s, ServerLevel level, String c) {
        s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withLevel(level).withSuppressedOutput(), c);
    }
}
