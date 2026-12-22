package br.yuri.impostos;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/** Um dia de economia: produzir, fabricar, comer, consumir, exportar e pagar imposto. */
final class Economia {
    static final String INICIADO = "impostos_iniciado";
    static final String COMIDA = "impostos_comida";
    static final String TRIGO = "impostos_trigo";
    static final String FERRO = "impostos_ferro";
    static final String LA = "impostos_la";
    static final String COURO = "impostos_couro";
    static final String BENS = "impostos_bens";
    static final String FOME = "impostos_fome";          // dias seguidos sem comer
    static final int DIAS_ATE_IR_EMBORA = 3;

    // Preços em centésimos de esmeralda
    static final int PRECO_COMIDA = 100, PRECO_MATERIAL = 200, PRECO_BEM = 500;

    // Relatório: "atual" vai acumulando e, no fim do ciclo, vira "ultimo".
    static final String[] ITENS = {COMIDA, FERRO, LA, COURO, BENS};
    static final String[] NOMES = {"Comida", "Ferro", "Lã", "Couro", "Produtos"};
    static final String[] TIPOS = {"prod", "venda", "export", "falta"};
    static final String FALTOU = "impostos_faltou";
    static final String CICLOS = "impostos_ciclos";

    private static void anotar(CompoundTag d, String tipo, String item, int n) {
        somar(d, "atual_" + tipo + "_" + item, n);
    }

    static int ultimo(CompoundTag d, String tipo, String item) {
        return d.getInt("ultimo_" + tipo + "_" + item);
    }

    private static void fecharRelatorio(CompoundTag d) {
        for (String tipo : TIPOS) {
            for (String item : ITENS) {
                String chave = tipo + "_" + item;
                d.putInt("ultimo_" + chave, d.getInt("atual_" + chave));
                d.putInt("atual_" + chave, 0);
            }
        }
    }

    private static void produzir(Villager chefe, Villager v, String item, int n) {
        somar(v.getPersistentData(), item, n);
        anotar(v.getPersistentData(), "prod", item, n);
        anotar(chefe.getPersistentData(), "prod", item, n);
    }

    private static void faltou(Villager chefe, Villager v, String item, int n, int preco) {
        CompoundTag d = v.getPersistentData();
        anotar(chefe.getPersistentData(), "falta", item, n);
        String nome = NOMES[java.util.Arrays.asList(ITENS).indexOf(item)];
        String motivo = d.getInt(Impostos.CARTEIRA) < preco ? "sem dinheiro" : "ninguém vendendo";
        d.putString(FALTOU, nome + " (" + motivo + ")");
    }

    static void iniciar(Villager v) {
        CompoundTag d = v.getPersistentData();
        if (d.getBoolean(INICIADO)) return;
        d.putBoolean(INICIADO, true);
        d.putInt(Impostos.CARTEIRA, Math.max(1000, d.getInt(Impostos.CARTEIRA)));
        somar(d, COMIDA, 2);
    }

    /** Passa a colheita de verdade do fazendeiro para o estoque de comida. */
    static void recolherColheita(Villager chefe, Villager v) {
        if (v.getVillagerData().getProfession() != VillagerProfession.FARMER) return;
        CompoundTag d = v.getPersistentData();
        if (d.getInt(FOME) > 0) return;
        var inv = v.getInventory();
        int antes = d.getInt(COMIDA);
        int cenouras = 0, batatas = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            int n = s.getCount();
            if (s.is(Items.BREAD)) { somar(d, COMIDA, n); inv.removeItem(i, n); }
            else if (s.is(Items.WHEAT)) { somar(d, TRIGO, n); inv.removeItem(i, n); }
            else if (s.is(Items.BEETROOT)) { somar(d, COMIDA, n); inv.removeItem(i, n); }
            else if (s.is(Items.CARROT)) {
                int guarda = Math.min(n, Math.max(0, 4 - cenouras));   // sobra para replantar
                cenouras += guarda;
                if (n > guarda) { somar(d, COMIDA, n - guarda); inv.removeItem(i, n - guarda); }
            } else if (s.is(Items.POTATO)) {
                int guarda = Math.min(n, Math.max(0, 4 - batatas));
                batatas += guarda;
                if (n > guarda) { somar(d, COMIDA, n - guarda); inv.removeItem(i, n - guarda); }
            }
        }
        int paes = d.getInt(TRIGO) / 3;
        somar(d, COMIDA, paes);
        somar(d, TRIGO, -paes * 3);
        int colhido = d.getInt(COMIDA) - antes;
        anotar(d, "prod", COMIDA, colhido);
        anotar(chefe.getPersistentData(), "prod", COMIDA, colhido);
    }

    static void dia(ServerLevel level, Villager chefe, List<Villager> vila) {
        vila.forEach(Economia::iniciar);
        somar(chefe.getPersistentData(), CICLOS, 1);
        vila.forEach(v -> v.getPersistentData().putString(FALTOU, ""));

        // 1. Extrativistas (quem está com fome não trabalha)
        for (Villager v : vila) {
            CompoundTag d = v.getPersistentData();
            if (d.getInt(FOME) > 0) continue;
            var p = v.getVillagerData().getProfession();
            if (p == VillagerProfession.FISHERMAN) produzir(chefe, v, COMIDA, 4);
            else if (p == VillagerProfession.BUTCHER) produzir(chefe, v, COMIDA, 3);
            else if (p == VillagerProfession.SHEPHERD) produzir(chefe, v, LA, 3);
            else if (p == VillagerProfession.MASON) produzir(chefe, v, FERRO, 3);
            else if (p == VillagerProfession.LEATHERWORKER) produzir(chefe, v, COURO, 3);
            else if (p == VillagerProfession.NONE || p == VillagerProfession.NITWIT
                    || p == VillagerProfession.CLERIC) somar(d, Impostos.CARTEIRA, 100); // bicos
        }

        // 2. Artesãos: compram o material e só então fabricam
        for (Villager v : vila) {
            if (v.getPersistentData().getInt(FOME) > 0) continue;
            var p = v.getVillagerData().getProfession();
            if (p == VillagerProfession.TOOLSMITH || p == VillagerProfession.WEAPONSMITH
                    || p == VillagerProfession.ARMORER || p == VillagerProfession.FLETCHER) fabricar(chefe, vila, v, FERRO);
            else if (p == VillagerProfession.LIBRARIAN || p == VillagerProfession.CARTOGRAPHER) fabricar(chefe, vila, v, COURO);
        }

        // 3. Comer
        for (Villager v : vila) {
            CompoundTag d = v.getPersistentData();
            if (d.getInt(COMIDA) < 1) comprar(chefe, vila, v, COMIDA, PRECO_COMIDA);
            if (d.getInt(COMIDA) >= 1) {
                somar(d, COMIDA, -1);
                d.putInt(FOME, 0);
            } else {
                somar(d, FOME, 1);
                faltou(chefe, v, COMIDA, 1, PRECO_COMIDA);
            }
        }

        // 4. Quem tem dinheiro sobrando compra um produto ou um cobertor de lã
        for (Villager v : vila) {
            if (v.getPersistentData().getInt(Impostos.CARTEIRA) < 1500) continue;
            if (comprar(chefe, vila, v, BENS, PRECO_BEM)) somar(v.getPersistentData(), BENS, -1);
            else if (comprar(chefe, vila, v, LA, PRECO_MATERIAL)) somar(v.getPersistentData(), LA, -1);
        }

        // 5. Sobras vendidas para fora, pela metade do preço (provisório até os wandering traders)
        for (Villager v : vila) {
            exportar(chefe, v, COMIDA, 10, PRECO_COMIDA / 2);
            exportar(chefe, v, LA, 4, PRECO_MATERIAL / 2);
            exportar(chefe, v, FERRO, 4, PRECO_MATERIAL / 2);
            exportar(chefe, v, COURO, 4, PRECO_MATERIAL / 2);
            exportar(chefe, v, BENS, 1, PRECO_BEM / 2);
        }

        // 6. Imposto por cabeça e quem vai embora
        CompoundTag cofre = chefe.getPersistentData();
        for (Villager v : vila) {
            CompoundTag d = v.getPersistentData();
            if (d.getInt(FOME) >= DIAS_ATE_IR_EMBORA) {
                avisar(level, chefe, Component.empty().append(v.getDisplayName()).append(" foi embora da vila por falta de comida."));
                v.discard();
                continue;
            }
            int imposto = Math.min(d.getInt(Impostos.CARTEIRA), cofre.getInt(Impostos.TAXA_CABECA) * 100);
            somar(d, Impostos.CARTEIRA, -imposto);
            somar(cofre, Impostos.COFRE, imposto);
            somar(cofre, "atual_arrecadado", imposto);
        }
        vila.forEach(v -> fecharRelatorio(v.getPersistentData()));
        fecharRelatorio(cofre);
        cofre.putInt("ultimo_arrecadado", cofre.getInt("atual_arrecadado"));
        cofre.putInt("atual_arrecadado", 0);
        // Repõe um golem perdido por ciclo, pago pelo cofre.
        if (cofre.hasUUID(Guerra.DESAFIANTE) && cofre.getInt(Guerra.GUARDAS) < Guerra.QUANTOS
                && cofre.getInt(Impostos.COFRE) >= Guerra.CUSTO_GOLEM) {
            somar(cofre, Impostos.COFRE, -Guerra.CUSTO_GOLEM);
            Guerra.criarGolem(chefe, true);
            avisar(level, chefe, Component.literal("Um novo golem foi contratado com o dinheiro do cofre."));
        }
        long famintos = vila.stream().filter(v -> v.isAlive() && v.getPersistentData().getInt(FOME) > 0).count();
        if (famintos > 0) avisar(level, chefe, Component.literal(famintos + " villager(s) com fome na vila."));
    }

    private static void fabricar(Villager chefe, List<Villager> vila, Villager artesao, String material) {
        CompoundTag d = artesao.getPersistentData();
        if (d.getInt(BENS) >= 3) return;                      // estoque cheio
        while (d.getInt(material) < 2) {
            if (!comprar(chefe, vila, artesao, material, PRECO_MATERIAL)) {
                faltou(chefe, artesao, material, 2 - d.getInt(material), PRECO_MATERIAL);
                return;
            }
        }
        somar(d, material, -2);
        produzir(chefe, artesao, BENS, 1);
    }

    /** Compra 1 unidade de outro morador, com imposto sobre a venda. */
    private static boolean comprar(Villager chefe, List<Villager> vila, Villager comprador, String item, int preco) {
        CompoundTag c = comprador.getPersistentData();
        if (c.getInt(Impostos.CARTEIRA) < preco) return false;
        for (Villager vendedor : vila) {
            CompoundTag d = vendedor.getPersistentData();
            if (vendedor == comprador || d.getInt(item) < 1) continue;
            somar(d, item, -1);
            somar(c, item, 1);
            anotar(chefe.getPersistentData(), "venda", item, 1);
            somar(c, Impostos.CARTEIRA, -preco);
            receber(chefe, d, preco);
            return true;
        }
        return false;
    }

    private static void exportar(Villager chefe, Villager v, String item, int reserva, int preco) {
        CompoundTag d = v.getPersistentData();
        int n = Math.min(4, d.getInt(item) - reserva);
        if (n <= 0) return;
        somar(d, item, -n);
        anotar(chefe.getPersistentData(), "export", item, n);
        receber(chefe, d, n * preco);
    }

    private static void receber(Villager chefe, CompoundTag vendedor, int valor) {
        CompoundTag cofre = chefe.getPersistentData();
        int imposto = valor * cofre.getInt(Impostos.TAXA_VENDA) / 100;
        somar(cofre, Impostos.COFRE, imposto);
        somar(cofre, "atual_arrecadado", imposto);
        somar(vendedor, Impostos.CARTEIRA, valor - imposto);
    }

    private static void somar(CompoundTag d, String chave, int n) {
        d.putInt(chave, d.getInt(chave) + n);
    }

    private static void avisar(ServerLevel level, Villager chefe, Component texto) {
        for (var p : level.players()) {
            if (p.distanceTo(chefe) < 128) p.displayClientMessage(texto, false);
        }
    }
}
