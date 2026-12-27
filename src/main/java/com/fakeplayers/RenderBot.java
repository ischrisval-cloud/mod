package com.fakeplayers;

import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderLivingBase;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.layers.LayerArrow;
import net.minecraft.client.renderer.entity.layers.LayerBipedArmor;
import net.minecraft.client.renderer.entity.layers.LayerHeldItem;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.util.ResourceLocation;

public class RenderBot extends RenderLivingBase<EntityBot> {
    private final ModelPlayer wide = new ModelPlayer(0F, false);
    private final ModelPlayer slim = new ModelPlayer(0F, true);

    public RenderBot(RenderManager manager) {
        super(manager, new ModelPlayer(0F, false), 0.5F);
        addLayer(new LayerBipedArmor(this));
        addLayer(new LayerHeldItem(this));
        addLayer(new LayerArrow(this));
    }

    @Override
    public void doRender(EntityBot e, double x, double y, double z, float yaw, float partial) {
        ModelPlayer model = "slim".equals(DefaultPlayerSkin.getSkinType(e.getUniqueID())) ? slim : wide;
        model.isSneak = e.isSneaking();
        model.rightArmPose = e.getHeldItemMainhand().isEmpty() ? ModelBiped.ArmPose.EMPTY : ModelBiped.ArmPose.ITEM;
        mainModel = model;
        super.doRender(e, x, e.isSneaking() ? y - 0.125 : y, z, yaw, partial);
    }

    @Override
    protected void preRenderCallback(EntityBot e, float partial) {
        GlStateManager.scale(0.9375F, 0.9375F, 0.9375F);
    }

    @Override
    protected ResourceLocation getEntityTexture(EntityBot e) {
        return DefaultPlayerSkin.getDefaultSkin(e.getUniqueID());
    }
}
