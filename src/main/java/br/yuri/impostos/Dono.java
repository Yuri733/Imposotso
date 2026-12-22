package br.yuri.impostos;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/** Quem manda na vila: o dono e os colíderes, guardados no próprio chefe. */
final class Dono {
    static final String NOME = "impostos_dono_nome";
    static final String COLIDERES = "impostos_colideres";

    static boolean ehDono(Villager chefe, UUID id) {
        var d = chefe.getPersistentData();
        return d.hasUUID(Guerra.DESAFIANTE) && d.getUUID(Guerra.DESAFIANTE).equals(id);
    }

    static boolean ehLider(Villager chefe, UUID id) {
        return ehDono(chefe, id) || chefe.getPersistentData().getCompound(COLIDERES).contains(id.toString());
    }

    static void assumir(Villager chefe, Player player) {
        var d = chefe.getPersistentData();
        d.putUUID(Guerra.DESAFIANTE, player.getUUID());
        d.putString(NOME, player.getGameProfile().getName());
        nomear(chefe);
    }

    static void nomear(Villager chefe) {
        String nome = chefe.getPersistentData().getString(NOME);
        chefe.setCustomName(Component.literal(nome.isEmpty() ? "Chefe da Vila" : "Chefe da Vila de " + nome));
    }

    static void alternarColider(Villager chefe, Player player) {
        var d = chefe.getPersistentData();
        var lista = d.getCompound(COLIDERES);
        String id = player.getUUID().toString();
        boolean tinha = lista.contains(id);
        if (tinha) lista.remove(id);
        else lista.putString(id, player.getGameProfile().getName());
        d.put(COLIDERES, lista);
        player.displayClientMessage(Component.literal(tinha
                ? "Você não é mais colíder da vila."
                : "Você agora é colíder da vila."), false);
    }
}
