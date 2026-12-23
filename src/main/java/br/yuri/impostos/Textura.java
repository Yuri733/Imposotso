package br.yuri.impostos;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.VillagerRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Só no cliente: desenha por cima do villager o png indicado em "textura:" no txt. */
final class Textura {
    private static final Map<VillagerProfession, Optional<ResourceLocation>> CACHE = new HashMap<>();

    static void registrar(IEventBus bus) {
        bus.addListener(Textura::camadas);
    }

    private static void camadas(EntityRenderersEvent.AddLayers event) {
        CACHE.clear();
        VillagerRenderer renderer = event.getRenderer(EntityType.VILLAGER);
        if (renderer != null) renderer.addLayer(new Camada(renderer));
    }

    private static Optional<ResourceLocation> carregar(VillagerProfession profissao) {
        String arquivo = Config.de(profissao).textura();
        if (!arquivo.toLowerCase().endsWith(".png")) return Optional.empty();
        var caminho = Config.PASTA.resolve("texturas").resolve(arquivo);
        if (!Files.isRegularFile(caminho)) return Optional.empty();
        try (var entrada = Files.newInputStream(caminho)) {
            var textura = new DynamicTexture(NativeImage.read(entrada));
            return Optional.of(Minecraft.getInstance().getTextureManager().register("impostos_textura", textura));
        } catch (Exception erro) {
            return Optional.empty();
        }
    }

    private static final class Camada extends RenderLayer<Villager, VillagerModel<Villager>> {
        Camada(RenderLayerParent<Villager, VillagerModel<Villager>> pai) {
            super(pai);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffer, int luz, Villager villager, float a, float b,
                           float c, float d, float e, float f) {
            if (villager.isInvisible() || villager.isBaby()) return;
            CACHE.computeIfAbsent(villager.getVillagerData().getProfession(), Textura::carregar)
                    .ifPresent(t -> renderColoredCutoutModel(getParentModel(), t, pose, buffer, luz, villager, -1));
        }
    }
}
