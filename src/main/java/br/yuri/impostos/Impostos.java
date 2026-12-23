package br.yuri.impostos;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.TradeWithVillagerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.List;

@Mod("impostos")
public class Impostos {
    // Dinheiro guardado em centésimos de esmeralda, para a porcentagem não se perder no arredondamento.
    static final String CHEFE = "impostos_chefe";
    static final String COFRE = "impostos_cofre";
    static final String TAXA_CABECA = "impostos_cabeca";   // esmeraldas por dia
    static final String TAXA_VENDA = "impostos_venda";     // porcentagem
    static final String CARTEIRA = "impostos_carteira";
    static final String DIA = "impostos_dia";
    static final int RAIO = 64;

    public Impostos(IEventBus modBus) {
        if (FMLEnvironment.dist.isClient()) Textura.registrar(modBus);
        NeoForge.EVENT_BUS.addListener(this::interagir);
        NeoForge.EVENT_BUS.addListener(this::negociar);
        NeoForge.EVENT_BUS.addListener(this::passarDia);
        Guerra.registrar();
    }

    static List<Villager> moradores(Villager chefe) {
        return chefe.level().getEntitiesOfClass(Villager.class, chefe.getBoundingBox().inflate(RAIO),
                v -> v.isAlive() && !v.isBaby() && !v.getPersistentData().getBoolean(CHEFE));
    }

    // Nitwit nunca procura bloco de trabalho; se o chefe já tinha um, ele é liberado.
    private static void semEmprego(Villager chefe) {
        if (chefe.getVillagerData().getProfession() == VillagerProfession.NITWIT) return;
        chefe.releasePoi(MemoryModuleType.JOB_SITE);
        chefe.releasePoi(MemoryModuleType.POTENTIAL_JOB_SITE);
        chefe.setVillagerData(chefe.getVillagerData().setProfession(VillagerProfession.NITWIT));
        chefe.refreshBrain((ServerLevel) chefe.level());
    }

    /** O chefe se rende e passa a governar para o jogador. */
    static void render(Villager chefe) {
        var data = chefe.getPersistentData();
        data.putBoolean(CHEFE, true);
        data.putInt(TAXA_CABECA, 1);
        data.putInt(TAXA_VENDA, 10);
        data.putLong(DIA, chefe.level().getDayTime() / 24000L);
    }

    private void interagir(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Villager villager) || event.getHand() != InteractionHand.MAIN_HAND) return;
        var player = event.getEntity();
        boolean chefe = villager.getPersistentData().getBoolean(CHEFE);
        if (!event.getLevel().isClientSide() && villager.getPersistentData().getInt(Economia.VIAGEM) > 0) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }
        // Agachado + bloco de esmeralda desafia o villager a ser o chefe.
        boolean nomear = !chefe && player.isShiftKeyDown() && player.getMainHandItem().is(Items.EMERALD_BLOCK);
        boolean lutando = villager.getPersistentData().getBoolean(Guerra.LUTA);
        if (lutando) nomear = false;
        if (!event.getLevel().isClientSide() && lutando) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            player.displayClientMessage(Component.literal("Chefe: Primeiro derrote meus golems!"), true);
            return;
        }
        if (!chefe && !nomear) {
            // Quem está com fome não trabalha (o servidor é quem sabe disso).
            if (!event.getLevel().isClientSide() && villager.getPersistentData().getInt(Economia.FOME) > 0) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
                player.displayClientMessage(Component.literal("Estou com fome, não vou trabalhar."), true);
            }
            return;
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getLevel().isClientSide()) return;

        if (nomear) {
            if (!villager.level().getEntitiesOfClass(Villager.class, villager.getBoundingBox().inflate(RAIO),
                    v -> v.getPersistentData().getBoolean(CHEFE)
                            || v.getPersistentData().getBoolean(Guerra.LUTA)).isEmpty()) {
                player.sendSystemMessage(Component.literal("Essa vila já tem um chefe."));
                return;
            }
            villager.setCustomName(Component.literal("Chefe da Vila"));
            villager.setPersistenceRequired();
            semEmprego(villager);
            Guerra.comecar(villager, player);
            player.getMainHandItem().shrink(1);
            return;
        }
        if (!villager.getPersistentData().hasUUID(Guerra.DESAFIANTE)) Dono.assumir(villager, player);
        if (!Dono.ehLider(villager, player.getUUID())) {
            player.displayClientMessage(Component.literal(
                    "Essa vila é de " + villager.getPersistentData().getString(Dono.NOME) + "."), true);
            return;
        }
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, p) -> new MenuChefe(id, inventory, villager),
                Component.literal("Chefe da Vila")));
    }

    private void negociar(TradeWithVillagerEvent event) {
        if (!(event.getAbstractVillager() instanceof Villager villager) || villager.level().isClientSide()) return;
        MerchantOffer offer = event.getMerchantOffer();
        var data = villager.getPersistentData();
        int carteira = data.getInt(CARTEIRA);

        if (offer.getResult().is(Items.EMERALD)) {
            // O villager comprou do jogador: a carteira dele diminui.
            carteira = Math.max(0, carteira - offer.getResult().getCount() * 100);
        } else if (offer.getCostA().is(Items.EMERALD)) {
            // O villager vendeu: recebe e paga o imposto da transação.
            int valor = offer.getCostA().getCount() * 100;
            var chefes = villager.level().getEntitiesOfClass(Villager.class, villager.getBoundingBox().inflate(RAIO),
                    v -> v.getPersistentData().getBoolean(CHEFE));
            int imposto = 0;
            if (!chefes.isEmpty()) {
                var chefe = chefes.get(0).getPersistentData();
                imposto = valor * chefe.getInt(TAXA_VENDA) / 100;
                chefe.putInt(COFRE, chefe.getInt(COFRE) + imposto);
            }
            carteira += valor - imposto;
        }
        data.putInt(CARTEIRA, carteira);
    }

    private void passarDia(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % 100 != 0) return;
        long hoje = level.getDayTime() / 24000L;
        var chefes = level.getEntities(EntityType.VILLAGER, v -> v.getPersistentData().getBoolean(CHEFE));
        for (Villager chefe : chefes) {
            semEmprego(chefe); // conserta chefes criados na versão anterior
            var data = chefe.getPersistentData();
            List<Villager> vila = moradores(chefe);
            Economia.preparar(chefe, vila);
            if (hoje == data.getLong(DIA)) continue;
            data.putLong(DIA, hoje);
            Economia.dia(level, chefe, vila);
        }
    }
}
