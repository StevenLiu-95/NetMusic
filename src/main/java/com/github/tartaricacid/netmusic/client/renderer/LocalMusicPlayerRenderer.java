package com.github.tartaricacid.netmusic.client.renderer;

import com.github.tartaricacid.netmusic.NetMusic;
import com.github.tartaricacid.netmusic.client.model.ModelMusicPlayer;
import com.github.tartaricacid.netmusic.compat.sable.SableCompat;
import com.github.tartaricacid.netmusic.tileentity.TileEntityLocalMusicPlayer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.StringUtils;

public class LocalMusicPlayerRenderer implements BlockEntityRenderer<TileEntityLocalMusicPlayer> {
    public static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(NetMusic.MOD_ID, "textures/block/music_player.png");
    public static LocalMusicPlayerRenderer INSTANCE;

    private final ModelMusicPlayer model;
    private final Font font;
    private final BlockEntityRenderDispatcher dispatcher;

    public LocalMusicPlayerRenderer(BlockEntityRendererProvider.Context context) {
        this.model = new ModelMusicPlayer(context.bakeLayer(ModelMusicPlayer.LAYER));
        this.font = context.getFont();
        this.dispatcher = context.getBlockEntityRenderDispatcher();
        INSTANCE = this;
    }

    @Override
    public void render(TileEntityLocalMusicPlayer player, float partialTicks, PoseStack poseStack, MultiBufferSource buffer, int packedLight, int packedOverlay) {
        Direction facing = player.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
        ModelPart disc = this.model.getDiscBone();
        disc.visible = true;
        if (player.isPlaying() && !player.isPaused()) {
            player.clientDiscAngle += 0.18F;
        }
        disc.yRot = player.clientDiscAngle;
        this.renderModel(poseStack, buffer, packedLight, facing);
        this.renderLyric(player, partialTicks, poseStack, buffer, packedLight);
    }

    public void renderItem(PoseStack poseStack, MultiBufferSource buffer, int packedLight, Direction facing) {
        ModelPart disc = this.model.getDiscBone();
        disc.visible = true;
        disc.yRot = 0.0F;
        this.renderModel(poseStack, buffer, packedLight, facing);
    }

    public void renderModel(PoseStack poseStack, MultiBufferSource buffer, int packedLight, Direction facing) {
        poseStack.pushPose();
        poseStack.scale(0.75F, 0.75F, 0.75F);
        poseStack.translate(0.5 / 0.75, 1.5, 0.5 / 0.75);
        poseStack.mulPose(Axis.YP.rotationDegrees(180 - facing.get2DDataValue() * 90));
        poseStack.mulPose(Axis.ZP.rotationDegrees(180));
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityTranslucent(TEXTURE));
        this.model.renderToBuffer(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
        poseStack.popPose();
    }

    private void renderLyric(TileEntityLocalMusicPlayer player, float partialTicks, PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        if (!player.isShowLyrics() || !player.isPlaying() || StringUtils.isBlank(player.clientLyric)) {
            return;
        }
        Camera camera = this.dispatcher.camera;
        Component line = Component.literal(player.clientLyric);
        poseStack.pushPose();
        poseStack.translate(0.5, 1.55, 0.5);
        Vec3 lookVector = SableCompat.getLookVector(player.getBlockPos(), camera, partialTicks);
        if (lookVector != null) {
            double length = Math.sqrt(lookVector.x * lookVector.x + lookVector.z * lookVector.z);
            float yRot = (float) Math.toDegrees(Math.atan2(-lookVector.x, lookVector.z));
            float xRot = (float) -Math.toDegrees(Math.atan2(lookVector.y, length));
            poseStack.mulPose(Axis.YN.rotationDegrees(yRot));
            poseStack.mulPose(Axis.XN.rotationDegrees(-xRot));
        } else {
            poseStack.mulPose(Axis.YN.rotationDegrees(camera.getYRot()));
            poseStack.mulPose(Axis.XN.rotationDegrees(-camera.getXRot()));
        }
        poseStack.scale(-0.025F, -0.025F, 0.025F);
        float opacity = Minecraft.getInstance().options.getBackgroundOpacity(0.25F);
        int background = (int) (opacity * 255.0F) << 24;
        float width = -this.font.width(line) / 2.0F;
        this.font.drawInBatch(line, width, 0, player.getLyricColor(), false, poseStack.last().pose(), buffer, Font.DisplayMode.NORMAL, background, packedLight);
        poseStack.popPose();
    }

    @Override
    public boolean shouldRenderOffScreen(TileEntityLocalMusicPlayer player) {
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(TileEntityLocalMusicPlayer player) {
        BlockPos pos = player.getBlockPos();
        return new AABB(pos.getX() - 1, pos.getY(), pos.getZ() - 1, pos.getX() + 2, pos.getY() + 2, pos.getZ() + 2);
    }
}
