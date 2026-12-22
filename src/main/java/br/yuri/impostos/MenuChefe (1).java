package br.yuri.impostos;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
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

/** Menu em forma de baú: os itens são botões. Não precisa de tela própria no cliente. */
public class MenuChefe extends ChestMenu {
    private final Villager chefe;

    private boolean verCarteiras;
    private int pagina;

    public MenuChefe(int id, Inventory inventory, Villager chefe) {
        super(MenuType.GENERIC_9x3, id, inventory, new SimpleContainer(27), 3);
        this.chefe = chefe;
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
            ItemStack stack = new ItemStack(Items.EMERALD);
            stack.set(DataComponents.CUSTOM_NAME, Component.empty().append(v.getDisplayName())
                    .append(": " + esmeraldas(v.getPersistentData().getInt(Impostos.CARTEIRA)) + " esm. | comida: " + v.getPersistentData().getInt(Economia.COMIDA)
                    + (v.getPersistentData().getInt(Economia.FOME) > 0 ? " | COM FOME" : "")));
            getContainer().setItem(i, stack);
        }
        if (paginas > 1) botao(25, Items.ARROW, "Próxima página (" + (pagina + 1) + "/" + paginas + ")");
        botao(26, Items.BARRIER, "Voltar");
    }

    private void desenhar() {
        getContainer().clearContent();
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
        botao(16, Items.BELL, "Ver carteiras (" + Impostos.moradores(chefe).size() + " moradores)");
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (type == ClickType.PICKUP && !player.level().isClientSide()) {
            var data = chefe.getPersistentData();
            int cabeca = data.getInt(Impostos.TAXA_CABECA);
            int venda = data.getInt(Impostos.TAXA_VENDA);
            if (verCarteiras) {
                if (slot == 25) pagina++;
                if (slot == 26) verCarteiras = false;
            } else switch (slot) {
                case 16 -> verCarteiras = true;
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
