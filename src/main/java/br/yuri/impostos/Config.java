package br.yuri.impostos;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lê os txt de config/impostos. Arquivo que não existe é criado com o padrão. */
final class Config {
    private static final Logger LOG = LoggerFactory.getLogger("impostos");
    static final Path PASTA = FMLPaths.CONFIGDIR.get().resolve("impostos");

    record Profissao(Map<String, Integer> compra, Map<String, Integer> produz,
                     String ferramenta, int diasFerramenta, int viagem, String textura, boolean trabalha) {}

    record Dados(Map<String, Profissao> profissoes, Map<String, Integer> precos,
                 List<String> comidas, List<String> luxos, int estoqueMaximo) {}

    private static volatile Dados dados;

    static Dados get() {
        if (dados == null) carregar();
        return dados;
    }

    static Profissao de(VillagerProfession p) {
        String nome = BuiltInRegistries.VILLAGER_PROFESSION.getKey(p).getPath();
        Profissao achada = get().profissoes().get(nome);
        return achada != null ? achada : new Profissao(Map.of(), Map.of(), null, 0, 0, "padrao", false);
    }

    /** Preço em centésimos de esmeralda. Item sem preço vale 2 esmeraldas. */
    static int preco(String item) {
        return get().precos().getOrDefault(item, 200);
    }

    static synchronized void carregar() {
        Map<String, Profissao> profissoes = new HashMap<>();
        for (var profissao : BuiltInRegistries.VILLAGER_PROFESSION) {
            var id = BuiltInRegistries.VILLAGER_PROFESSION.getKey(profissao);
            String nome = id.getPath();
            if (nome.equals("none") || nome.equals("nitwit")) continue;
            var c = ler(nome + ".txt", padrao(nome));

            String ferramenta = null;
            int dias = 0;
            for (var e : lista(c.getOrDefault("consome", "")).entrySet()) {
                ferramenta = e.getKey();
                dias = e.getValue();
                break;
            }
            String viaja = c.getOrDefault("viaja", "não").toLowerCase();
            int viagem = viaja.startsWith("sim") ? Math.max(1, numero(viaja, 2)) : 0;

            profissoes.put(nome, new Profissao(lista(c.getOrDefault("compra", "")), lista(c.getOrDefault("produz", "")),
                    ferramenta, dias, viagem, c.getOrDefault("textura", "padrao"),
                    c.getOrDefault("trabalha", "não").toLowerCase().startsWith("sim")));
        }

        var geral = ler("geral.txt", """
                comida: minecraft:bread, minecraft:cooked_cod, minecraft:cooked_beef, minecraft:carrot, minecraft:potato, minecraft:beetroot
                luxo: minecraft:book, minecraft:map, minecraft:iron_chestplate, minecraft:white_wool
                estoque_maximo: 12
                """);

        Map<String, Integer> precos = new HashMap<>();
        for (var e : ler("precos.txt", PRECOS).entrySet()) {
            try {
                precos.put(e.getKey(), (int) Math.round(Double.parseDouble(e.getValue().replace(',', '.')) * 100));
            } catch (NumberFormatException erro) {
                LOG.warn("precos.txt: preço inválido em {}", e.getKey());
            }
        }

        dados = new Dados(profissoes, precos,
                List.copyOf(lista(geral.getOrDefault("comida", "minecraft:bread")).keySet()),
                new ArrayList<>(lista(geral.getOrDefault("luxo", "")).keySet()),
                Math.max(1, numero(geral.getOrDefault("estoque_maximo", "12"), 12)));
    }

    /** Linhas "chave: valor". Em precos.txt a linha é "item preço". */
    private static Map<String, String> ler(String arquivo, String padrao) {
        String texto = padrao;
        try {
            Path caminho = PASTA.resolve(arquivo);
            if (Files.exists(caminho)) {
                texto = new String(Files.readAllBytes(caminho), StandardCharsets.UTF_8).replace("\uFEFF", "");
            } else {
                Files.createDirectories(PASTA);
                Files.writeString(caminho, padrao);
            }
        } catch (IOException erro) {
            LOG.warn("Não consegui abrir {}: {}", arquivo, erro.toString());
        }
        Map<String, String> mapa = new LinkedHashMap<>();
        for (String linha : texto.split("\\R")) {
            linha = linha.trim();
            if (linha.isEmpty() || linha.startsWith("#")) continue;
            String[] partes = arquivo.equals("precos.txt") ? linha.split("\\s+", 2) : linha.split(":", 2);
            if (partes.length == 2) mapa.put(partes[0].trim().toLowerCase(), partes[1].trim());
        }
        return mapa;
    }

    /** "minecraft:iron_ingot 2, minecraft:stick" vira item -> quantidade. */
    private static Map<String, Integer> lista(String texto) {
        Map<String, Integer> mapa = new LinkedHashMap<>();
        for (String parte : texto.split(",")) {
            String[] p = parte.trim().split("\\s+");
            if (p[0].isEmpty()) continue;
            var id = ResourceLocation.tryParse(p[0]);
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
                LOG.warn("Item desconhecido na configuração: {}", p[0]);
                continue;
            }
            mapa.put(id.toString(), p.length > 1 ? Math.max(1, numero(p[1], 1)) : 1);
        }
        return mapa;
    }

    private static int numero(String texto, int padrao) {
        String digitos = texto.replaceAll("\\D", "");
        return digitos.isEmpty() || digitos.length() > 6 ? padrao : Integer.parseInt(digitos);
    }

    private static String modelo(String compra, String produz, String consome, String trabalha) {
        return """
                # compra: item quantidade, item quantidade   (gasto a cada ciclo de produção)
                # produz: item quantidade, item quantidade
                # consome: ferramenta dias                   (quantos dias de trabalho ela dura)
                # viaja: não  ou  sim 3                      (some 3 ciclos e volta com o que produz)
                # textura: padrao  ou  arquivo.png           (arquivo em config/impostos/texturas)
                # trabalha: sim = usa a IA do fazendeiro     (só funciona para o farmer)
                compra: %s
                produz: %s
                consome: %s
                viaja: não
                textura: padrao
                trabalha: %s
                """.formatted(compra, produz, consome, trabalha);
    }

    private static String padrao(String nome) {
        return switch (nome) {
            case "farmer" -> modelo("", "", "", "sim");
            case "fisherman" -> modelo("", "minecraft:cooked_cod 4", "minecraft:fishing_rod 10", "não");
            case "butcher" -> modelo("", "minecraft:cooked_beef 3", "", "não");
            case "shepherd" -> modelo("", "minecraft:white_wool 3", "minecraft:shears 10", "não");
            case "mason" -> modelo("", "minecraft:iron_ingot 3", "minecraft:stone_pickaxe 10", "não");
            case "leatherworker" -> modelo("", "minecraft:leather 3", "", "não");
            case "toolsmith" -> modelo("minecraft:iron_ingot 2",
                    "minecraft:stone_pickaxe 1, minecraft:shears 1, minecraft:fishing_rod 1", "", "não");
            case "weaponsmith" -> modelo("minecraft:iron_ingot 2", "minecraft:iron_sword 1", "", "não");
            case "armorer" -> modelo("minecraft:iron_ingot 2", "minecraft:iron_chestplate 1", "", "não");
            case "fletcher" -> modelo("minecraft:iron_ingot 1", "minecraft:arrow 8", "", "não");
            case "librarian" -> modelo("minecraft:leather 2", "minecraft:book 1", "", "não");
            case "cartographer" -> modelo("minecraft:leather 1", "minecraft:map 1", "", "não");
            default -> modelo("", "", "", "não");
        };
    }

    private static final String PRECOS = """
            # item preço-em-esmeraldas
            minecraft:bread 1
            minecraft:carrot 1
            minecraft:potato 1
            minecraft:beetroot 1
            minecraft:cooked_cod 1
            minecraft:cooked_beef 1
            minecraft:iron_ingot 2
            minecraft:leather 2
            minecraft:white_wool 2
            minecraft:arrow 0.5
            minecraft:stone_pickaxe 3
            minecraft:shears 3
            minecraft:fishing_rod 3
            minecraft:book 5
            minecraft:map 5
            minecraft:iron_sword 5
            minecraft:iron_chestplate 8
            """;
}
