package br.yuri.impostos;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.minecraft.world.phys.EntityHitResult;

import java.util.List;

/** A luta contra o chefe e os golems que ele comanda. */
final class Guerra {
    static final String LUTA = "impostos_luta";
    static final String GUARDAS = "impostos_guardas";        // golems vivos
    static final String DESAFIANTE = "impostos_desafiante";  // depois da vitória, o dono
    static final String CHEFE_DO_GOLEM = "impostos_chefe_golem";
    static final String PEDRA = "impostos_pedra";
    static final String ALVO = "impostos_alvo";              // quem atacou um líder
    static final String ALVO_ATE = "impostos_alvo_ate";
    static final int QUANTOS = 3;
    static final int MAXIMO = 8;                             // limite ao recrutar
    static final int CUSTO_GOLEM = 2000;                     // 20 esmeraldas, em centésimos

    static final String MUSICA_ATE = "impostos_musica_ate";
    static final ResourceLocation PIGSTEP = ResourceLocation.withDefaultNamespace("music_disc.pigstep");
    static final int DURACAO_PIGSTEP = 149 * 20;             // em ticks

    /** Toca Pigstep presa ao jogador e repete enquanto a luta durar. */
    private static void musica(Villager chefe) {
        var d = chefe.getPersistentData();
        if (!(chefe.level().getPlayerByUUID(d.getUUID(DESAFIANTE)) instanceof ServerPlayer p)) return;
        long agora = chefe.level().getGameTime();
        if (!p.isAlive() || p.distanceTo(chefe) > 48) {
            if (d.getLong(MUSICA_ATE) > 0) pararMusica(chefe, p);
        } else if (agora >= d.getLong(MUSICA_ATE)) {
            p.connection.send(new ClientboundStopSoundPacket(null, SoundSource.MUSIC)); // cala a música ambiente
            p.connection.send(new ClientboundSoundEntityPacket(
                    Holder.direct(SoundEvent.createVariableRangeEvent(PIGSTEP)),
                    SoundSource.RECORDS, p, 1.0F, 1.0F, chefe.level().getRandom().nextLong()));
            d.putLong(MUSICA_ATE, agora + DURACAO_PIGSTEP);
        }
    }

    private static void pararMusica(Villager chefe, ServerPlayer p) {
        p.connection.send(new ClientboundStopSoundPacket(PIGSTEP, SoundSource.RECORDS));
        chefe.getPersistentData().putLong(MUSICA_ATE, 0);
    }

    /** Foguetes em volta do chefe, sempre ao ar livre para não explodir na cara de ninguém. */
    private static void fogos(Villager chefe) {
        var level = chefe.level();
        for (int i = 0; i < 8; i++) {
            var pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING,
                    chefe.blockPosition().offset(level.getRandom().nextInt(13) - 6, 0, level.getRandom().nextInt(13) - 6));
            var forma = i % 2 == 0 ? FireworkExplosion.Shape.LARGE_BALL : FireworkExplosion.Shape.STAR;
            var explosao = new FireworkExplosion(forma, IntList.of(0x17DD62, 0xFFD700), IntList.of(0xFFFFFF), true, true);
            ItemStack foguete = new ItemStack(Items.FIREWORK_ROCKET);
            foguete.set(DataComponents.FIREWORKS, new Fireworks(1 + i % 3, List.of(explosao)));
            level.addFreshEntity(new FireworkRocketEntity(level, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, foguete));
        }
    }

    static void registrar() {
        NeoForge.EVENT_BUS.addListener(Guerra::tick);
        NeoForge.EVENT_BUS.addListener(Guerra::morte);
        NeoForge.EVENT_BUS.addListener(Guerra::pedrada);
        NeoForge.EVENT_BUS.addListener(Guerra::defender);
        NeoForge.EVENT_BUS.addListener(Guerra::golpe);
        NeoForge.EVENT_BUS.addListener(Guerra::naoAtacarLider);
    }

    static void comecar(Villager chefe, Player player) {
        var d = chefe.getPersistentData();
        d.putBoolean(LUTA, true);
        Dono.assumir(chefe, player);
        d.putInt(GUARDAS, 0);
        chefe.setInvulnerable(true);
        for (int i = 0; i < QUANTOS; i++) criarGolem(chefe, false);
        player.displayClientMessage(Component.literal("Chefe: Quer mandar aqui? Passe pelos meus golems!"), false);
    }

    static void criarGolem(Villager chefe, boolean aliado) {
        var level = (ServerLevel) chefe.level();
        IronGolem golem = EntityType.IRON_GOLEM.create(level);
        if (golem == null) return;
        int n = chefe.getPersistentData().getInt(GUARDAS);
        var pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                chefe.blockPosition().offset(n % 2 == 0 ? 3 : -3, 0, n % 3 == 0 ? 3 : -3));
        golem.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        golem.getPersistentData().putUUID(CHEFE_DO_GOLEM, chefe.getUUID());
        golem.setPlayerCreated(aliado);
        golem.setPersistenceRequired();
        level.addFreshEntity(golem);
        chefe.getPersistentData().putInt(GUARDAS, n + 1);
    }

    private static Villager chefeDe(IronGolem golem) {
        if (!(golem.level() instanceof ServerLevel level) || !golem.getPersistentData().hasUUID(CHEFE_DO_GOLEM)) return null;
        return level.getEntity(golem.getPersistentData().getUUID(CHEFE_DO_GOLEM)) instanceof Villager v ? v : null;
    }

    private static void tick(EntityTickEvent.Post event) {
        if (event.getEntity().level().isClientSide()) return;

        // O chefe fica parado enquanto há um jogador por perto.
        if (event.getEntity() instanceof Villager v) {
            var d = v.getPersistentData();
            if (!d.getBoolean(Impostos.CHEFE) && !d.getBoolean(LUTA)) return;
            boolean perto = v.level().getNearestPlayer(v, 5) != null;
            v.setNoAi(perto && (v.isNoAi() || v.onGround()));
            if (d.getBoolean(LUTA)) musica(v);
            return;
        }

        if (!(event.getEntity() instanceof IronGolem golem)) return;
        if (golem.tickCount % 10 == 0) perseguir(golem);
        Villager chefe = chefeDe(golem);
        if (chefe == null || !chefe.getPersistentData().getBoolean(LUTA)) return;
        Player alvo = golem.level().getPlayerByUUID(chefe.getPersistentData().getUUID(DESAFIANTE));
        if (alvo == null || !alvo.isAlive() || alvo.isCreative() || alvo.isSpectator() || golem.distanceTo(alvo) > 32) return;

        golem.setTarget(alvo);
        golem.setPersistentAngerTarget(alvo.getUUID());
        golem.setRemainingPersistentAngerTime(200);

        double altura = alvo.getY() - golem.getY();
        double dx = alvo.getX() - golem.getX(), dz = alvo.getZ() - golem.getZ();
        double plano = Math.sqrt(dx * dx + dz * dz);

        // Alcance de até 4 blocos de altura.
        if (altura > 1.5 && altura <= 4 && plano < 2.5) {
            if (golem.tickCount % 20 == 0) golem.doHurtTarget(alvo);
        } else if ((altura > 4 || plano > 4) && golem.tickCount % 40 == 0 && golem.hasLineOfSight(alvo)) {
            Snowball pedra = new Snowball(golem.level(), golem);
            pedra.setItem(new ItemStack(Items.COBBLESTONE));
            pedra.getPersistentData().putBoolean(PEDRA, true);
            pedra.shoot(dx, alvo.getEyeY() - pedra.getY() + plano * 0.15, dz, 1.6F, 1.0F);
            golem.level().addFreshEntity(pedra);
        }
    }

    private static void pedrada(ProjectileImpactEvent event) {
        var pedra = event.getProjectile();
        if (pedra.level().isClientSide() || !pedra.getPersistentData().getBoolean(PEDRA)) return;
        if (event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() instanceof Player p) {
            p.hurt(pedra.damageSources().thrown(pedra, pedra.getOwner()), 8.0F);
        }
    }

    private static void morte(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof IronGolem golem)) return;
        Villager chefe = chefeDe(golem);
        if (chefe == null) return;
        var d = chefe.getPersistentData();
        d.putInt(GUARDAS, Math.max(0, d.getInt(GUARDAS) - 1));
        if (!d.getBoolean(LUTA)) return;

        Player p = chefe.level().getPlayerByUUID(d.getUUID(DESAFIANTE));
        if (d.getInt(GUARDAS) > 0) {
            if (p != null) p.displayClientMessage(Component.literal("Golems restantes: " + d.getInt(GUARDAS)), true);
            return;
        }
        d.putBoolean(LUTA, false);
        chefe.setInvulnerable(false);
        Impostos.render(chefe);
        fogos(chefe);
        Dono.nomear(chefe);
        if (p instanceof ServerPlayer jogador) {
            pararMusica(chefe, jogador);
            premiar(jogador);
        }
        if (p != null) p.displayClientMessage(Component.literal("Chefe: Eu me rendo. A vila é sua."), false);
    }

    /** Se um líder apanhar, os golems da vila dele marcam o agressor, mesmo que seja jogador. */
    private static void defender(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Player vitima) || vitima.level().isClientSide()) return;
        if (!(event.getSource().getEntity() instanceof LivingEntity agressor) || agressor == vitima) return;
        alertar(vitima, agressor);
    }

    /** Pega o soco em si, mesmo que o dano seja anulado. */
    private static void golpe(AttackEntityEvent event) {
        if (!(event.getTarget() instanceof Player vitima) || vitima.level().isClientSide()) return;
        alertar(vitima, event.getEntity());
    }

    private static void alertar(Player vitima, LivingEntity agressor) {
        int chamados = 0;
        boolean lider = !vitima.level().getEntitiesOfClass(Villager.class, vitima.getBoundingBox().inflate(Impostos.RAIO),
                v -> v.getPersistentData().getBoolean(Impostos.CHEFE) && Dono.ehLider(v, vitima.getUUID())).isEmpty();
        for (IronGolem golem : vitima.level().getEntitiesOfClass(IronGolem.class, vitima.getBoundingBox().inflate(48))) {
            if (golem == agressor) continue;
            // Golem contratado sabe quem é o chefe; golem natural segue o chefe mais perto.
            Villager chefe = chefeDe(golem);
            if (chefe == null) {
                chefe = golem.level().getEntitiesOfClass(Villager.class, golem.getBoundingBox().inflate(Impostos.RAIO),
                        v -> v.getPersistentData().getBoolean(Impostos.CHEFE)).stream().findFirst().orElse(null);
            }
            if (chefe == null || !Dono.ehLider(chefe, vitima.getUUID())) continue;
            if (agressor instanceof Player && Dono.ehLider(chefe, agressor.getUUID())) continue;

            var marca = golem.getPersistentData();
            if (!marca.hasUUID(ALVO) || !marca.getUUID(ALVO).equals(agressor.getUUID())) chamados++;
            golem.getPersistentData().putUUID(ALVO, agressor.getUUID());
            golem.getPersistentData().putLong(ALVO_ATE, golem.level().getGameTime() + 600); // 30 segundos
            golem.setPlayerCreated(false); // golem "feito por jogador" não pode atacar jogadores
            perseguir(golem);
        }
        if (chamados > 0) {
            vitima.displayClientMessage(Component.literal(chamados + " golem(s) vindo te defender!"), true);
        } else if (lider && agressor instanceof Player
                && vitima.level().getEntitiesOfClass(IronGolem.class, vitima.getBoundingBox().inflate(48)).isEmpty()) {
            vitima.displayClientMessage(Component.literal("Nenhum golem por perto para te defender."), true);
        }
    }

    /** Mantém o golem em cima do agressor até ele morrer ou o tempo acabar. */
    private static void perseguir(IronGolem golem) {
        var d = golem.getPersistentData();
        if (!d.hasUUID(ALVO) || !(golem.level() instanceof ServerLevel level)) return;
        if (level.getGameTime() > d.getLong(ALVO_ATE)
                || !(level.getEntity(d.getUUID(ALVO)) instanceof LivingEntity alvo) || !alvo.isAlive()) {
            d.remove(ALVO);
            golem.setTarget(null);
            golem.stopBeingAngry();
            return;
        }
        golem.setTarget(alvo);
        if (alvo instanceof Player) {
            golem.setPersistentAngerTarget(alvo.getUUID());
            golem.setRemainingPersistentAngerTime(200);
        }
    }

    /** Golem de vila conquistada nunca se volta contra o dono nem contra os colíderes. */
    private static void naoAtacarLider(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof IronGolem golem) || golem.level().isClientSide()) return;
        if (!(event.getNewAboutToBeSetTarget() instanceof Player alvo)) return;
        var chefes = golem.level().getEntitiesOfClass(Villager.class, golem.getBoundingBox().inflate(Impostos.RAIO),
                v -> v.getPersistentData().getBoolean(Impostos.CHEFE) && Dono.ehLider(v, alvo.getUUID()));
        if (!chefes.isEmpty()) event.setCanceled(true);
    }

    private static void premiar(ServerPlayer jogador) {
        var conquista = jogador.server.getAdvancements()
                .get(ResourceLocation.fromNamespaceAndPath("impostos", "vitoria"));
        if (conquista != null) jogador.getAdvancements().award(conquista, "venceu");
    }
}
