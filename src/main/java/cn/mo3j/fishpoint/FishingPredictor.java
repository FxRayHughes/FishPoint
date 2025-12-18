package cn.mo3j.fishpoint;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import org.lwjgl.opengl.GL11;

/**
 * 钓鱼落点预测器
 * 基于原版 EntityFishHook 的 shoot() 和 onUpdate() 方法精确模拟
 */
@Mod.EventBusSubscriber(modid = Reference.MOD_ID, value = Side.CLIENT)
public class FishingPredictor {

    private static final int CIRCLE_SEGMENTS = 32;
    private static final double CIRCLE_RADIUS = 0.5;
    private static final int MAX_TICKS = 500;

    @SubscribeEvent
    public static void onRenderWorld(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = mc.player;
        World world = mc.world;

        if (player == null || world == null) return;

        // 检查是否手持钓鱼竿
        boolean holdingRod = player.getHeldItemMainhand().getItem() instanceof ItemFishingRod ||
                            player.getHeldItemOffhand().getItem() instanceof ItemFishingRod;
        if (!holdingRod) return;

        // 如果已经有鱼钩抛出，不显示预测
        if (player.fishEntity != null) return;

        // 模拟鱼钩并获取水面落点
        Vec3d landingPoint = simulateFishHook(player, world);
        if (landingPoint == null) return;

        // 渲染圆圈
        renderCircle(landingPoint);
    }

    /**
     * 精确模拟 EntityFishHook 的 shoot() 和 onUpdate()
     * 完全按照原版代码逻辑
     */
    private static Vec3d simulateFishHook(EntityPlayer player, World world) {
        // ============ 原版 shoot() 方法的初始化逻辑 ============
        float f = player.rotationPitch;
        float f1 = player.rotationYaw;

        float f2 = MathHelper.cos(-f1 * ((float)Math.PI / 180F) - (float)Math.PI);
        float f3 = MathHelper.sin(-f1 * ((float)Math.PI / 180F) - (float)Math.PI);
        float f4 = -MathHelper.cos(-f * ((float)Math.PI / 180F));
        float f5 = MathHelper.sin(-f * ((float)Math.PI / 180F));

        // 初始位置：玩家位置 - 偏移
        double posX = player.posX - (double)f3 * 0.3D;
        double posY = player.posY + (double)player.getEyeHeight();
        double posZ = player.posZ - (double)f2 * 0.3D;

        // 初始速度方向
        double motionX = (double)(-f3);
        double motionY = (double)MathHelper.clamp(-(f5 / f4), -5.0F, 5.0F);
        double motionZ = (double)(-f2);

        // 归一化并应用速度
        float f6 = MathHelper.sqrt(motionX * motionX + motionY * motionY + motionZ * motionZ);
        motionX = motionX * (0.6D / (double)f6 + 0.5D);
        motionY = motionY * (0.6D / (double)f6 + 0.5D);
        motionZ = motionZ * (0.6D / (double)f6 + 0.5D);

        // ============ 模拟 onUpdate() 的飞行物理 ============
        for (int tick = 0; tick < MAX_TICKS; tick++) {
            // 检查当前方块
            BlockPos blockPos = new BlockPos(posX, posY, posZ);
            IBlockState blockState = world.getBlockState(blockPos);
            Material material = blockState.getMaterial();

            // 检查是否在水中
            if (material == Material.WATER) {
                float liquidHeight = BlockLiquid.getBlockLiquidHeight(blockState, world, blockPos);

                if (liquidHeight > 0.0F) {
                    // 鱼钩入水，计算水面位置
                    double waterSurfaceY = blockPos.getY() + liquidHeight;
                    return new Vec3d(posX, waterSurfaceY, posZ);
                }
            }

            // 碰撞检测
            Vec3d currentPos = new Vec3d(posX, posY, posZ);
            Vec3d nextPos = new Vec3d(posX + motionX, posY + motionY, posZ + motionZ);
            RayTraceResult rayTrace = world.rayTraceBlocks(currentPos, nextPos, false, true, false);

            if (rayTrace != null && rayTrace.typeOfHit == RayTraceResult.Type.BLOCK) {
                BlockPos hitPos = rayTrace.getBlockPos();
                IBlockState hitState = world.getBlockState(hitPos);
                if (hitState.getMaterial() == Material.WATER) {
                    float lh = BlockLiquid.getBlockLiquidHeight(hitState, world, hitPos);
                    return new Vec3d(rayTrace.hitVec.x, hitPos.getY() + lh, rayTrace.hitVec.z);
                }
                // 碰到固体方块，不显示
                return null;
            }

            // 更新位置
            posX += motionX;
            posY += motionY;
            posZ += motionZ;

            // 世界边界检查
            if (posY < 0 || posY > 256) {
                return null;
            }

            // 原版物理更新
            BlockPos newBlockPos = new BlockPos(posX, posY, posZ);
            Material newMaterial = world.getBlockState(newBlockPos).getMaterial();
            if (newMaterial != Material.WATER) {
                motionY -= 0.03D;  // 重力
            }

            motionX *= 0.92D;
            motionY *= 0.92D;
            motionZ *= 0.92D;
        }

        return null;
    }

    /**
     * 渲染落点圆圈
     */
    private static void renderCircle(Vec3d pos) {
        double camX = TileEntityRendererDispatcher.staticPlayerX;
        double camY = TileEntityRendererDispatcher.staticPlayerY;
        double camZ = TileEntityRendererDispatcher.staticPlayerZ;

        double x = pos.x - camX;
        double y = pos.y - camY + 0.01;
        double z = pos.z - camZ;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.disableDepth();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        GlStateManager.disableLighting();
        GlStateManager.glLineWidth(3.0f);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();

        // 绘制白色圆圈
        buffer.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double angle = 2.0 * Math.PI * i / CIRCLE_SEGMENTS;
            double circleX = x + Math.cos(angle) * CIRCLE_RADIUS;
            double circleZ = z + Math.sin(angle) * CIRCLE_RADIUS;
            buffer.pos(circleX, y, circleZ).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        }
        tessellator.draw();

        // 绘制中心十字
        buffer.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        double cs = CIRCLE_RADIUS * 0.3;
        buffer.pos(x - cs, y, z).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        buffer.pos(x + cs, y, z).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        buffer.pos(x, y, z - cs).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        buffer.pos(x, y, z + cs).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        tessellator.draw();

        GlStateManager.enableDepth();
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.enableLighting();
        GlStateManager.popMatrix();
    }
}
