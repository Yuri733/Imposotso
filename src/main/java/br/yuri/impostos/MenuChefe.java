package br.yuri.impostos;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Menu em forma de baú: os itens são botões. Não precisa de tela própria no cliente. */
public class MenuChefe extends ChestMenu {
    private final Villager chefe;

    private boolean verCarteiras;
    private boolean verMercado;
    private boolean verColideres;
    private List<ServerPlayer> listados = List.of();
    private final Player quem;
    private int pagina;

    public MenuChefe(int id, Inventory inventory, Villager chefe) {
        super(MenuType.GENERIC_9x3, id, inventory, new SimpleContainer(27), 3);
        this.chefe = chefe;
        this.quem = inventory.player;
        desenhar();
    }

    private void botao(int slot, Item item, String nome) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(nome));
        getContainer().setItem(slot, stack);
    }

    private static String esmeraldas(int centesimos) {
        return String.format("%d,%02d", centesimos / 100, centesimos % 100);
    }

    private void desenharCarteiras() {
        var lista = Impostos.moradores(chefe);
        int paginas = Math.max(1, (lista.size() + 23) / 24);
        pagina %= paginas;
        for (int i = 0; i < 24 && pagina * 24 + i < lista.size(); i++) {
            Villager v = lista.get(pagina * 24 + i);
            CompoundTag d = v.getPersistentData();
            List<Component> linhas = new ArrayList<>();
            linhas.add(Component.literal("Carteira: " + esmeraldas(d.getInt(Impostos.CARTEIRA))));
            linhas.add(Component.literal("Estoque:"));
            var estoque = Economia.estoque(v);
            for (String item : estoque.getAllKeys()) {
                linhas.add(Component.literal("  ").append(Economia.nomeDoItem(item)).append(": " + estoque.getInt(item)));
            }
            var feito = Economia.relatorio(v, "prod");
            for (String item : feito.getAllKeys()) {
                linhas.add(Component.literal("Produziu " + feito.getInt(item) + "x ").append(Economia.nomeDoItem(item)));
            }
            int viagem = d.getInt(Economia.VIAGEM);
            if (viagem > 0) linhas.add(Component.literal("VIAJANDO (volta em " + viagem + " ciclo(s))"));
            String faltou = d.getString(Economia.FALTOU);
            if (!faltou.isEmpty()) linhas.add(Component.literal("Faltou: " + faltou));
            int fome = d.getInt(Economia.FOME);
            if (fome > 0) linhas.add(Component.literal("COM FOME há " + fome + " dia(s)"));
            Item icone = fome > 0 ? Items.ROTTEN_FLESH : !faltou.isEmpty() ? Items.REDSTONE : Items.EMERALD;
            ItemStack stack = new ItemStack(icone);
            stack.set(DataComponents.CUSTOM_NAME, v.getDisplayName().copy());
            stack.set(DataComponents.LORE, new ItemLore(linhas));
            getContainer().setItem(i, stack);
        }
        if (paginas > 1) botao(25, Items.ARROW, "Próxima página (" + (pagina + 1) + "/" + paginas + ")");
        botao(26, Items.BARRIER, "Voltar");
    }

    private void desenharMercado() {
        var vila = Impostos.moradores(chefe);
        var prod = Economia.relatorio(chefe, "prod");
        var venda = Economia.relatorio(chefe, "venda");
        var export = Economia.relatorio(chefe, "export");
        var falta = Economia.relatorio(chefe, "falta");
        Set<String> itens = new TreeSet<>();
        vila.forEach(v -> itens.addAll(Economia.estoque(v).getAllKeys()));
        for (var r : List.of(prod, venda, export, falta)) itens.addAll(r.getAllKeys());

        int slot = 0;
        for (String item : itens) {
            if (slot == 4) slot++;
            if (slot >= 26) break;
            int estoque = vila.stream().mapToInt(v -> Economia.tem(v, item)).sum();
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(item)));
            var nome = Economia.nomeDoItem(item).copy();
            stack.set(DataComponents.CUSTOM_NAME, falta.getInt(item) > 0 ? nome.append(" - EM FALTA") : nome);
            stack.set(DataComponents.LORE, new ItemLore(List.of(
                    Component.literal("Estoque na vila: " + estoque),
                    Component.literal("Produzido: " + prod.getInt(item)),
                    Component.literal("Vendido na vila: " + venda.getInt(item)),
                    Component.literal("Vendido para fora: " + export.getInt(item)),
                    Component.literal("Déficit: " + falta.getInt(item)))));
            getContainer().setItem(slot++, stack);
        }
        botao(4, Items.GOLD_INGOT, "Impostos no último dia: " + esmeraldas(chefe.getPersistentData().getInt("ultimo_arrecadado")));
        botao(26, Items.BARRIER, "Voltar");
    }

    private void desenharColideres() {
        listados = ((ServerLevel) chefe.level()).getServer().getPlayerList().getPlayers().stream()
                .filter(p -> !Dono.ehDono(chefe, p.getUUID())).limit(25).toList();
        for (int i = 0; i < listados.size(); i++) {
            ServerPlayer p = listados.get(i);
            boolean colider = Dono.ehLider(chefe, p.getUUID());
            ItemStack cabeca = new ItemStack(Items.PLAYER_HEAD);
            cabeca.set(DataComponents.PROFILE, new ResolvableProfile(p.getGameProfile()));
            cabeca.set(DataComponents.CUSTOM_NAME, Component.literal(p.getGameProfile().getName()));
            cabeca.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(
                    colider ? "Colíder. Clique para remover." : "Clique para tornar colíder."))));
            getContainer().setItem(i, cabeca);
        }
        if (listados.isEmpty()) botao(13, Items.PAPER, "Nenhum outro jogador online");
        botao(26, Items.BARRIER, "Voltar");
    }

    private void desenhar() {
        getContainer().clearContent();
        if (verColideres) {
            desenharColideres();
            return;
        }
        if (verMercado) {
            desenharMercado();
            return;
        }
        if (verCarteiras) {
            desenharCarteiras();
            return;
        }
        var data = chefe.getPersistentData();
        int cabeca = data.getInt(Impostos.TAXA_CABECA);
        int venda = data.getInt(Impostos.TAXA_VENDA);

        botao(1, Items.LIME_DYE, "Subir imposto por cabeça");
        botao(10, Items.PLAYER_HEAD, "Por cabeça: " + cabeca + " esmeralda(s) por dia");
        botao(19, Items.RED_DYE, "Baixar imposto por cabeça");

        botao(3, Items.LIME_DYE, "Subir imposto por venda");
        botao(12, Items.PAPER, "Por venda: " + venda + "%");
        botao(21, Items.RED_DYE, "Baixar imposto por venda");

        botao(14, Items.EMERALD, "Coletar cofre: " + data.getInt(Impostos.COFRE) / 100 + " esmeralda(s)");
        botao(16, Items.BELL, "Ver moradores (" + Impostos.moradores(chefe).size() + ")");
        botao(23, Items.BOOK, "Resumo do mercado");
        botao(7, Items.CHEST, "Depositar no cofre: clique = 10, shift+clique = todas. Você tem " + noInventario(quem));
        botao(5, Items.IRON_BLOCK, "Recrutar golem (" + Guerra.CUSTO_GOLEM / 100 + " esmeraldas, cofre + inventário) - "
                + data.getInt(Guerra.GUARDAS) + "/" + Guerra.MAXIMO);
        if (Dono.ehDono(chefe, quem.getUUID())) botao(25, Items.NAME_TAG, "Colíderes");
        botao(8, Items.CLOCK, "Passar um ciclo agora (teste). Ciclos: " + data.getInt(Economia.CICLOS));
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (type == ClickType.QUICK_MOVE && slot == 7 && !verCarteiras && !verMercado && !verColideres
                && !player.level().isClientSide()) {
            depositar(player, Integer.MAX_VALUE);
            desenhar();
        }
        if (type == ClickType.PICKUP && !player.level().isClientSide()) {
            var data = chefe.getPersistentData();
            int cabeca = data.getInt(Impostos.TAXA_CABECA);
            int venda = data.getInt(Impostos.TAXA_VENDA);
            if (verColideres) {
                if (slot == 26) verColideres = false;
                else if (slot >= 0 && slot < listados.size()) Dono.alternarColider(chefe, listados.get(slot));
            } else if (verMercado) {
                if (slot == 26) verMercado = false;
            } else if (verCarteiras) {
                if (slot == 25) pagina++;
                if (slot == 26) verCarteiras = false;
            } else switch (slot) {
                case 16 -> verCarteiras = true;
                case 23 -> verMercado = true;
                case 5 -> recrutar(player);
                case 7 -> depositar(player, 10);
                case 25 -> verColideres = Dono.ehDono(chefe, player.getUUID());
                case 8 -> {
                    var vila = Impostos.moradores(chefe);
                    Economia.dia((ServerLevel) chefe.level(), chefe, vila);
                }
                case 1 -> data.putInt(Impostos.TAXA_CABECA, Math.min(10, cabeca + 1));
                case 19 -> data.putInt(Impostos.TAXA_CABECA, Math.max(0, cabeca - 1));
                case 3 -> data.putInt(Impostos.TAXA_VENDA, Math.min(100, venda + 5));
                case 21 -> data.putInt(Impostos.TAXA_VENDA, Math.max(0, venda - 5));
                case 14 -> coletar(player);
                default -> { }
            }
            desenhar();
        }
        // Nunca chama o super: assim ninguém tira os botões do menu.
        broadcastFullState();
    }

    private void recrutar(Player player) {
        var data = chefe.getPersistentData();
        String aviso;
        if (data.getInt(Guerra.GUARDAS) >= Guerra.MAXIMO) {
            aviso = "A guarda já está cheia.";
        } else if (data.getInt(Impostos.COFRE) / 100 + noInventario(player) < Guerra.CUSTO_GOLEM / 100) {
            aviso = "Faltam esmeraldas: são " + Guerra.CUSTO_GOLEM / 100 + " somando cofre e inventário.";
        } else {
            int doCofre = Math.min(data.getInt(Impostos.COFRE) / 100, Guerra.CUSTO_GOLEM / 100);
            data.putInt(Impostos.COFRE, data.getInt(Impostos.COFRE) - doCofre * 100);
            tirar(player, Guerra.CUSTO_GOLEM / 100 - doCofre);
            Guerra.criarGolem(chefe, true);
            aviso = "Golem recrutado!";
        }
        player.displayClientMessage(Component.literal(aviso), false);
    }

    private static int noInventario(Player player) {
        return player.getInventory().countItem(Items.EMERALD);
    }

    private static void tirar(Player player, int quantas) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && quantas > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.is(Items.EMERALD)) continue;
            int n = Math.min(quantas, stack.getCount());
            stack.shrink(n);
            quantas -= n;
        }
        inv.setChanged();
    }

    private void depositar(Player player, int maximo) {
        int n = Math.min(maximo, noInventario(player));
        if (n <= 0) {
            player.displayClientMessage(Component.literal("Você não tem esmeraldas no inventário."), false);
            return;
        }
        tirar(player, n);
        var data = chefe.getPersistentData();
        data.putInt(Impostos.COFRE, data.getInt(Impostos.COFRE) + n * 100);
        player.displayClientMessage(Component.literal(n + " esmeralda(s) depositada(s) no cofre."), false);
    }

    private void coletar(Player player) {
        var data = chefe.getPersistentData();
        int cofre = data.getInt(Impostos.COFRE);
        int total = cofre / 100;
        data.putInt(Impostos.COFRE, cofre % 100);
        while (total > 0) {
            int parte = Math.min(64, total);
            player.getInventory().placeItemBackInInventory(new ItemStack(Items.EMERALD, parte));
            total -= parte;
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return chefe.isAlive() && player.distanceTo(chefe) < 8;
    }
}
