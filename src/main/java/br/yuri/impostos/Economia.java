package br.yuri.impostos;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Um ciclo de economia. O que cada profissão faz vem dos txt (ver Config). */
final class Economia {
    static final String INICIADO = "impostos_iniciado";
    static final String ESTOQUE = "impostos_estoque";    // item -> quantidade
    static final String TRIGO = "impostos_trigo";
    static final String FOME = "impostos_fome";          // dias seguidos sem comer
    static final String FALTOU = "impostos_faltou";
    static final String CICLOS = "impostos_ciclos";
    static final String VIAGEM = "impostos_viagem";      // ciclos que faltam para voltar
    static final String USOS = "impostos_usos";          // dias restantes da ferramenta
    static final int DIAS_ATE_IR_EMBORA = 3;
    private static final String PAO = "minecraft:bread";

    static CompoundTag estoque(Villager v) {
        return v.getPersistentData().getCompound(ESTOQUE);
    }

    static int tem(Villager v, String item) {
        return estoque(v).getInt(item);
    }

    private static void guardar(Villager v, String item, int n) {
        CompoundTag e = estoque(v);
        int total = e.getInt(item) + n;
        if (total > 0) e.putInt(item, total);
        else e.remove(item);
        v.getPersistentData().put(ESTOQUE, e);
    }

    // Relatório: "atual" vai acumulando e, no fim do ciclo, vira "ultimo".
    private static void anotar(Villager dono, String tipo, String item, int n) {
        CompoundTag d = dono.getPersistentData();
        CompoundTag atual = d.getCompound("impostos_atual");
        CompoundTag doTipo = atual.getCompound(tipo);
        doTipo.putInt(item, doTipo.getInt(item) + n);
        atual.put(tipo, doTipo);
        d.put("impostos_atual", atual);
    }

    static CompoundTag relatorio(Villager dono, String tipo) {
        return dono.getPersistentData().getCompound("impostos_ultimo").getCompound(tipo);
    }

    private static void fecharRelatorio(Villager dono) {
        CompoundTag d = dono.getPersistentData();
        d.put("impostos_ultimo", d.getCompound("impostos_atual"));
        d.put("impostos_atual", new CompoundTag());
    }

    static void iniciar(Villager v) {
        CompoundTag d = v.getPersistentData();
        if (!d.getBoolean(INICIADO)) {
            d.putBoolean(INICIADO, true);
            d.putInt(Impostos.CARTEIRA, Math.max(1000, d.getInt(Impostos.CARTEIRA)));
            guardar(v, PAO, 2);
        }
        // Converte o estoque das versões anteriores.
        String[][] antigos = {{"impostos_comida", PAO}, {"impostos_ferro", "minecraft:iron_ingot"},
                {"impostos_la", "minecraft:white_wool"}, {"impostos_couro", "minecraft:leather"},
                {"impostos_bens", "minecraft:iron_sword"}};
        for (String[] a : antigos) {
            if (!d.contains(a[0])) continue;
            guardar(v, a[1], d.getInt(a[0]));
            d.remove(a[0]);
        }
    }

    /** Passa a colheita de verdade do fazendeiro para o estoque. */
    static void recolherColheita(Villager chefe, Villager v) {
        var p = v.getVillagerData().getProfession();
        if (p != VillagerProfession.FARMER || !Config.de(p).trabalha()) return;
        CompoundTag d = v.getPersistentData();
        if (d.getInt(FOME) > 0) return;
        var inv = v.getInventory();
        int cenouras = 0, batatas = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            int n = s.getCount();
            if (s.is(Items.WHEAT)) {
                d.putInt(TRIGO, d.getInt(TRIGO) + n);
                inv.removeItem(i, n);
                continue;
            }
            int colher = 0;
            if (s.is(Items.BREAD) || s.is(Items.BEETROOT)) {
                colher = n;
            } else if (s.is(Items.CARROT)) {
                int fica = Math.min(n, Math.max(0, 4 - cenouras));   // sobra para replantar
                cenouras += fica;
                colher = n - fica;
            } else if (s.is(Items.POTATO)) {
                int fica = Math.min(n, Math.max(0, 4 - batatas));
                batatas += fica;
                colher = n - fica;
            }
            if (colher > 0) {
                String item = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
                inv.removeItem(i, colher);
                produzir(chefe, v, item, colher);
            }
        }
        int paes = d.getInt(TRIGO) / 3;
        if (paes > 0) {
            d.putInt(TRIGO, d.getInt(TRIGO) - paes * 3);
            produzir(chefe, v, PAO, paes);
        }
    }

    /** Prepara os moradores antes de um ciclo ou de uma coleta. */
    static void preparar(Villager chefe, List<Villager> vila) {
        for (Villager v : vila) {
            iniciar(v);
            recolherColheita(chefe, v);
        }
    }

    static void dia(ServerLevel level, Villager chefe, List<Villager> vila) {
        Config.carregar();   // relê os txt: dá para ajustar sem reiniciar o jogo
        preparar(chefe, vila);
        CompoundTag cofre = chefe.getPersistentData();
        cofre.putInt(CICLOS, cofre.getInt(CICLOS) + 1);
        vila.forEach(v -> v.getPersistentData().putString(FALTOU, ""));

        // 1. Quem está viajando fica um ciclo mais perto de voltar
        List<Villager> presentes = new ArrayList<>();
        List<Villager> voltaram = new ArrayList<>();
        for (Villager v : vila) {
            CompoundTag d = v.getPersistentData();
            int faltam = d.getInt(VIAGEM);
            if (faltam > 1) {
                d.putInt(VIAGEM, faltam - 1);
                continue;
            }
            if (faltam == 1) {
                voltar(chefe, v);
                voltaram.add(v);
            }
            presentes.add(v);
        }

        // 2. Trabalho: primeiro quem não precisa comprar material
        presentes.stream()
                .filter(v -> !voltaram.contains(v) && v.getPersistentData().getInt(FOME) == 0)
                .sorted(Comparator.comparingInt(v -> Config.de(v.getVillagerData().getProfession()).compra().size()))
                .forEach(v -> trabalhar(chefe, presentes, v));
        presentes.removeIf(v -> v.getPersistentData().getInt(VIAGEM) > 0);

        // 3. Comer, 4. luxo, 5. vender sobras para fora pela metade do preço
        presentes.forEach(v -> comer(chefe, presentes, v));
        presentes.forEach(v -> consumirLuxo(chefe, presentes, v));
        presentes.forEach(v -> exportar(chefe, v));

        // 6. Imposto por cabeça e quem vai embora
        int famintos = 0;
        for (Villager v : presentes) {
            CompoundTag d = v.getPersistentData();
            if (d.getInt(FOME) >= DIAS_ATE_IR_EMBORA) {
                avisar(level, chefe, Component.empty().append(v.getDisplayName()).append(" foi embora da vila por falta de comida."));
                v.discard();
                continue;
            }
            if (d.getInt(FOME) > 0) famintos++;
            int imposto = Math.min(d.getInt(Impostos.CARTEIRA), cofre.getInt(Impostos.TAXA_CABECA) * 100);
            d.putInt(Impostos.CARTEIRA, d.getInt(Impostos.CARTEIRA) - imposto);
            arrecadar(cofre, imposto);
        }

        vila.forEach(Economia::fecharRelatorio);
        fecharRelatorio(chefe);
        cofre.putInt("ultimo_arrecadado", cofre.getInt("atual_arrecadado"));
        cofre.putInt("atual_arrecadado", 0);

        // Repõe um golem perdido por ciclo, pago pelo cofre.
        if (cofre.hasUUID(Guerra.DESAFIANTE) && cofre.getInt(Guerra.GUARDAS) < Guerra.QUANTOS
                && cofre.getInt(Impostos.COFRE) >= Guerra.CUSTO_GOLEM) {
            cofre.putInt(Impostos.COFRE, cofre.getInt(Impostos.COFRE) - Guerra.CUSTO_GOLEM);
            Guerra.criarGolem(chefe, true);
            avisar(level, chefe, Component.literal("Um novo golem foi contratado com o dinheiro do cofre."));
        }
        if (famintos > 0) avisar(level, chefe, Component.literal(famintos + " villager(s) com fome na vila."));
    }

    private static void trabalhar(Villager chefe, List<Villager> vila, Villager v) {
        var profissao = v.getVillagerData().getProfession();
        var c = Config.de(profissao);
        CompoundTag d = v.getPersistentData();
        if (c.produz().isEmpty()) {
            boolean colhe = profissao == VillagerProfession.FARMER && c.trabalha();
            if (!colhe) d.putInt(Impostos.CARTEIRA, d.getInt(Impostos.CARTEIRA) + 100);   // bicos
            return;
        }
        int maximo = Config.get().estoqueMaximo();
        if (c.produz().keySet().stream().allMatch(i -> tem(v, i) >= maximo)) return;      // estoque cheio

        for (var material : c.compra().entrySet()) {
            while (tem(v, material.getKey()) < material.getValue()) {
                if (!comprar(chefe, vila, v, material.getKey())) {
                    faltou(chefe, v, material.getKey(), material.getValue() - tem(v, material.getKey()));
                    return;
                }
            }
        }
        if (c.ferramenta() != null && !usarFerramenta(chefe, vila, v, c)) return;
        c.compra().forEach((item, n) -> guardar(v, item, -n));

        if (c.viagem() > 0) {
            partir(v, c.viagem());
        } else {
            c.produz().forEach((item, n) -> produzir(chefe, v, item, n));
        }
    }

    /** A primeira ferramenta é de graça; depois compra na vila ou manda vir de fora pelo dobro. */
    private static boolean usarFerramenta(Villager chefe, List<Villager> vila, Villager v, Config.Profissao c) {
        CompoundTag d = v.getPersistentData();
        if (!d.contains(USOS)) d.putInt(USOS, c.diasFerramenta());
        if (d.getInt(USOS) <= 0) {
            String item = c.ferramenta();
            if (tem(v, item) < 1 && !comprar(chefe, vila, v, item)) {
                int importado = Config.preco(item) * 2;
                if (d.getInt(Impostos.CARTEIRA) < importado) {
                    faltou(chefe, v, item, 1);
                    return false;
                }
                d.putInt(Impostos.CARTEIRA, d.getInt(Impostos.CARTEIRA) - importado);
                guardar(v, item, 1);
            }
            guardar(v, item, -1);
            d.putInt(USOS, c.diasFerramenta());
        }
        d.putInt(USOS, d.getInt(USOS) - 1);
        return true;
    }

    private static void partir(Villager v, int ciclos) {
        v.getPersistentData().putInt(VIAGEM, ciclos);
        v.stopSleeping();
        v.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, -1, 0, false, false));
        v.setNoAi(true);
        v.setInvulnerable(true);
    }

    private static void voltar(Villager chefe, Villager v) {
        v.getPersistentData().remove(VIAGEM);
        v.removeEffect(MobEffects.INVISIBILITY);
        v.setNoAi(false);
        v.setInvulnerable(false);
        Config.de(v.getVillagerData().getProfession()).produz().forEach((item, n) -> produzir(chefe, v, item, n));
    }

    private static void comer(Villager chefe, List<Villager> vila, Villager v) {
        CompoundTag d = v.getPersistentData();
        var comidas = Config.get().comidas();
        String prato = comidas.stream().filter(i -> tem(v, i) > 0).findFirst()
                .orElseGet(() -> comidas.stream().filter(i -> comprar(chefe, vila, v, i)).findFirst().orElse(null));
        if (prato != null) {
            guardar(v, prato, -1);
            d.putInt(FOME, 0);
        } else {
            d.putInt(FOME, d.getInt(FOME) + 1);
            faltou(chefe, v, comidas.isEmpty() ? PAO : comidas.get(0), 1);
        }
    }

    private static void consumirLuxo(Villager chefe, List<Villager> vila, Villager v) {
        if (v.getPersistentData().getInt(Impostos.CARTEIRA) < 1500) return;
        for (String item : Config.get().luxos()) {
            if (comprar(chefe, vila, v, item)) {
                guardar(v, item, -1);
                return;
            }
        }
    }

    private static void exportar(Villager chefe, Villager v) {
        for (String item : List.copyOf(estoque(v).getAllKeys())) {
            int reserva = Config.get().comidas().contains(item) ? 10 : 4;
            int n = Math.min(4, tem(v, item) - reserva);
            if (n <= 0) continue;
            guardar(v, item, -n);
            anotar(chefe, "export", item, n);
            receber(chefe, v, n * Config.preco(item) / 2);
        }
    }

    /** Compra 1 unidade de outro morador, com imposto sobre a venda. */
    private static boolean comprar(Villager chefe, List<Villager> vila, Villager comprador, String item) {
        CompoundTag c = comprador.getPersistentData();
        int preco = Config.preco(item);
        if (c.getInt(Impostos.CARTEIRA) < preco) return false;
        for (Villager vendedor : vila) {
            if (vendedor == comprador || vendedor.getPersistentData().getInt(VIAGEM) > 0 || tem(vendedor, item) < 1) continue;
            guardar(vendedor, item, -1);
            guardar(comprador, item, 1);
            anotar(chefe, "venda", item, 1);
            c.putInt(Impostos.CARTEIRA, c.getInt(Impostos.CARTEIRA) - preco);
            receber(chefe, vendedor, preco);
            return true;
        }
        return false;
    }

    private static void produzir(Villager chefe, Villager v, String item, int n) {
        guardar(v, item, n);
        anotar(v, "prod", item, n);
        anotar(chefe, "prod", item, n);
    }

    static Component nomeDoItem(String item) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(item))).getHoverName();
    }

    private static void faltou(Villager chefe, Villager v, String item, int n) {
        CompoundTag d = v.getPersistentData();
        anotar(chefe, "falta", item, n);
        String motivo = d.getInt(Impostos.CARTEIRA) < Config.preco(item) ? "sem dinheiro" : "ninguém vendendo";
        d.putString(FALTOU, nomeDoItem(item).getString() + " (" + motivo + ")");
    }

    private static void receber(Villager chefe, Villager vendedor, int valor) {
        CompoundTag cofre = chefe.getPersistentData();
        CompoundTag d = vendedor.getPersistentData();
        int imposto = valor * cofre.getInt(Impostos.TAXA_VENDA) / 100;
        arrecadar(cofre, imposto);
        d.putInt(Impostos.CARTEIRA, d.getInt(Impostos.CARTEIRA) + valor - imposto);
    }

    private static void arrecadar(CompoundTag cofre, int valor) {
        cofre.putInt(Impostos.COFRE, cofre.getInt(Impostos.COFRE) + valor);
        cofre.putInt("atual_arrecadado", cofre.getInt("atual_arrecadado") + valor);
    }

    private static void avisar(ServerLevel level, Villager chefe, Component texto) {
        for (var p : level.players()) {
            if (p.distanceTo(chefe) < 128) p.displayClientMessage(texto, false);
        }
    }
}
