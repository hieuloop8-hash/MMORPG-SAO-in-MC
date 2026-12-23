package com.saofulldive.client.cinematic;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.saofulldive.SAOModMain;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.gui.Font.DisplayMode;
import com.saofulldive.common.world.dimension.LabyrinthPocketArchitect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import static com.saofulldive.common.quest.floorone.FloorOneRaidTiming.*;

/** The two sets are local to the viewer. No terrain, daylight or dimension changes. */
@EventBusSubscriber(modid=SAOModMain.MOD_ID, value=Dist.CLIENT)
public final class FloorOneMemories {
    private final Matrix4f matrix;
    private final BufferBuilder vertices;

    private FloorOneMemories(Matrix4f matrix, BufferBuilder vertices) {
        this.matrix = matrix;
        this.vertices = vertices;
    }

    // A small, local Minecraft set, high above the hall. No world edits or chunk tickets.
    static Vec3 terrace() {
        var exit=LabyrinthPocketArchitect.getVictoryDoorPos(1);
        return new Vec3(exit.getX()+.5,SET_HEIGHT,exit.getZ()+5.5);
    }
    private static final MultiBufferSource.BufferSource props =
            MultiBufferSource.immediate(new ByteBufferBuilder(256*1024));
    private final PoseStack pose=new PoseStack();
    private static PlayerModel<LivingEntity> patient;
    private static com.saofulldive.client.renderer.item.NerveGearArmorRenderer headset;
    private static net.minecraft.world.item.ItemStack gear;

    @SubscribeEvent
    public static void decor(RenderLevelStageEvent event) {
        if (event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES || !ClientCinematicManager.isActive()) return;
        var s=ClientCinematicManager.getActiveScene();
        if (s==null || "terrace".equals(s.extraInfo)) return;
        float t=s.elapsed(event.getPartialTick().getGameTimeDeltaPartialTick(true));
        boolean ward="f1_diavel".equals(s.bossKey) && t+IMPACT>=WARD;
        if (!ward && (!"f1_departure".equals(s.bossKey) || !chapel(t) && !meadow(t))) return;
        Vec3 origin=chapel(t) ? Vec3.atBottomCenterOf(LabyrinthPocketArchitect.getVictoryDoorPos(1).offset(7,0,14))
                : terrace();
        var shift=origin.subtract(event.getCamera().getPosition());
        if (shift.lengthSqr()>144) return;
        Matrix4f m=new Matrix4f(event.getPoseStack().last().pose()).translate((float)shift.x,(float)shift.y,(float)shift.z);
        var v=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        var set=new FloorOneMemories(m,v);
        set.pose.mulPose(m);
        if (ward) set.ward(t+IMPACT-WARD);
        else if (chapel(t)) set.confessional(t-CHAPEL);
        else set.hills(t-REUNION);
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        try {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferUploader.drawWithShader(v.buildOrThrow());
        } finally { RenderSystem.enableCull(); }
        props.endBatch();
    }

    // All dimensions and positions here use blocks, with the origin on the floor.
    private void block(Block block,double x,double y,double z,double w,double h,double d) {
        pose.pushPose();
        pose.translate(x,y,z);
        pose.scale((float)w,(float)h,(float)d);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(block.defaultBlockState(),pose,props,
                LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
    private void block(Block b,double x,double y,double z) { block(b,x,y,z,1,1,1); }
    private void label(String text,double x,double y,double z,float scale,int color) {
        var font=Minecraft.getInstance().font;
        var m=new Matrix4f(matrix).translate((float)x,(float)y,(float)z).scale(scale,-scale,scale);
        font.drawInBatch(text,0,0,color,false,m,props,DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
    }

    private void vertex(double x,double y,double z,int color) {
        vertices.addVertex(matrix,(float)x,(float)y,(float)z).setColor(color|0xff000000);
    }
    private void wall(double l,double b,double r,double top,double z,int lower,int upper) {
        vertex(l,b,z,lower); vertex(r,b,z,lower); vertex(r,top,z,upper); vertex(l,top,z,upper);
    }
    private void ground(double l,double near,double r,double far,double y,int a,int b) {
        vertex(l,y,near,a);vertex(r,y,near,a);vertex(r,y,far,b);vertex(l,y,far,b);
    }
    private void ray(double x,double y,double u,double h,double z,double w,int color) {
        double d=w/Math.max(.001,Math.hypot(h-y,u-x)), a=d*(h-y), b=d*(x-u);
        vertex(x-a,y-b,z,color);vertex(u-a,h-b,z,color);
        vertex(u+a,h+b,z,color);vertex(x+a,y+b,z,color);
    }
    private void disk(double x,double y,double z,double radius,int color) {
        for(int i=0;i<32;i++){
            vertex(x,y,z,color);
            for(int j=i;j<=i+1;j++) vertex(x+radius*Math.cos(j*Math.PI/16),y+radius*Math.sin(j*Math.PI/16),z,color);
            vertex(x,y,z,color);
        }
    }
    private void confessional(float t) {
        wall(-20,-2,20,9,-1.95,0x100f1c,0x52425e);
        ground(-12,6,12,-2,.02,0x120e1a,0x5a3d38);
        for(int i=-5;i<=5;i++){
            double x=i*1.65;
            wall(x-.69,.24,x+.69,3.02,-1.90,0x835340,0x302033);
            wall(x-.61,.35,x+.61,3.04,-1.87,0xefac61,0x57599e);
            disk(x,3.04,-1.868,.61,0x9b7794);
            disk(x,3.04,-1.86,.42,0xf7d98e);
            for(int j=-2;j<=2;j++) {
                double xx=x+.24*j;
                wall(xx-.019,.34,xx+.019,3.12,-1.84,0x2b1c2a,0x3c2334);
            }
            for(int j=0;j<7;j++){
                double y=.34+j*.38;
                ray(x-.6,y,x+.6,y,-1.83,.016,0x482638);
                for(int k=0;k<5;k++){
                    double a=x-.6+.24*k;
                    ray(a,y,a+.24,y+.38,-1.815,.009,0x674855);
                }
            }
            wall(x-.83,-.1,x-.69,6,-1.71,0x482b26,0x1c1523);
            wall(x-.67,0,x+.67,.27,-1.69,0x3d2421,0x1a151d);
        }
        // Dark diamond lattice between the two booths.
        for(int j=-7;j<13;j++) {
            double y=j*.21;
            ray(-.021,y,.021,y+.16,.04,.019,0x1a1620);
            ray(.021,y+.16,-.021,y+.21,.04,.019,0x3f2930);
        }
        wall(-.088,-1,.088,5,-.14,0x291920,0x241b2c);
        wall(-.03,-1,.03,5,-.09,0x8c5230,0x523339);
        for(int i=0;i<94;i++){
            double x=Math.sin(i*351.1)*4+.1*Math.sin(t*.033+i);
            double y=(i*1.835+t*.003)%3.8;
            wall(x,y,x+.009,y+.01,-.56,0xe4ae73,0xffefcb);
        }
    }
    private void ward(float t) {
        // Two walls and an open window looking onto the trees.
        for (int x=-5;x<6;x++) for (int z=-3;z<=4;z++)
            block(((x+z)&1)==0?Blocks.POLISHED_DIORITE:Blocks.SMOOTH_QUARTZ,x,-1,z);
        for (int y=0;y<5;y++) {
            for (int x=-5;x<6;x++) if(y==0 || y>=4 || x<-2 || x>1)
                block(y==0?Blocks.LIGHT_BLUE_CONCRETE:Blocks.WHITE_CONCRETE,x,y,-3);
            for (int z=-2;z<5;z++) block(y==0?Blocks.LIGHT_BLUE_CONCRETE:Blocks.WHITE_CONCRETE,-5,y,z);
        }
        wall(-15,-4,15,9,-8,0xffeed7,0x7ec2e8);
        for(int x=-8;x<8;x++) {
            block(Blocks.OAK_LEAVES,x,.1+Math.cos(x*2)*.47,-6);
            block(Blocks.BIRCH_LEAVES,x,-.54,-5);
        }
        block(Blocks.SMOOTH_QUARTZ,-2.17,.95,-2.02,4.34,.13,.38);
        for(int i=-2;i<=2;i++) block(Blocks.IRON_BLOCK,i-.035,1,-2.18,.07,3,.09);
        for(int i=0;i<=9;i++) block(Blocks.WHITE_CONCRETE,-2,3.66-i*.122,-2.15,4,.039,.14);
        for(int i=0;i<7;i++)block(i%2==0?Blocks.CYAN_WOOL:Blocks.LIGHT_BLUE_WOOL,1.25+i*.19,.24,-1.87+i%2*.13,.205,3.6,.16);
        // Nightstand, drawers, little flower pot.
        block(Blocks.STRIPPED_BIRCH_WOOD,1.26,0,-1.42,.83,.96,.72);
        block(Blocks.SMOOTH_QUARTZ,1.21,.96,-1.45,.94,.08,.8);
        for(int i=0;i<3;i++) {
            block(Blocks.WHITE_CONCRETE,1.29,.06+.3*i,-.7,.77,.276,.05);
            block(Blocks.GRAY_CONCRETE,1.54,.19+.3*i,-.646,.26,.04,.06);
        }
        block(Blocks.POTTED_OXEYE_DAISY,1.15,1.04,-1.55);
        // Casters, bed frame, mattress, raised pillow and low side rails.
        for(int sx:new int[]{-1,1}) for(int sz:new int[]{-1,1}) {
            double x=sx*1.04-.045,z=sz*.51-.045;
            block(Blocks.IRON_BLOCK,x,.13,z,.09,.44,.09);
            block(Blocks.GRAY_CONCRETE,x-.045,0,z-.02,.18,.18,.14);
        }
        block(Blocks.SMOOTH_QUARTZ,-1.26,.48,-.645,2.52,.112,1.29);
        block(Blocks.WHITE_WOOL,-1.19,.59,-.59,2.38,.20,1.18);
        block(Blocks.SNOW_BLOCK,-1.13,.79,-.39,.65,.076,.78);
        block(Blocks.WHITE_CONCRETE,-1.28,.5,-.64,.09,.88,1.28);
        block(Blocks.IRON_BLOCK,1.21,.5,-.64,.065,.58,1.28);
        for (int side:new int[]{-1,1}) {
            double z=.609*side;
            for(int i=0;i<6;i++) block(Blocks.IRON_BLOCK,-1.13+i*.383,.59,z,.038,.38,.037);
            block(Blocks.QUARTZ_BLOCK,-1.14,.947,z,1.98,.044,.048);
        }
        block(Blocks.LIGHT_BLUE_WOOL,-.01,.798,-.566,1.19,.33,1.132);
        block(Blocks.WHITE_WOOL,-.058,.796,-.574,.16,.332,1.148);
        // IV stand and bag.
        block(Blocks.IRON_BLOCK,.63,.02,-.95,.037,2.12,.04);
        block(Blocks.IRON_BLOCK,.41,2.13,-.95,.29,.035,.04);
        block(Blocks.SEA_LANTERN,.37,1.75,-1.0,.166,.32,.106);
        ray(.443,1.74,.442,1.36,-.92,.008,0xcff4f9);
        ray(.442,1.36,-.22,1.04,-.92,.008,0xdaf8fe);
        // Player rig lies on its back. Chest rises only until the last contraction.
        if(patient==null) patient=new PlayerModel<>(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER),false);
        patient.young=false;
        float jolt=(float)(pulse(t,18,2)+.63*pulse(t,24,1.6)+.84*pulse(t,35,2.7)+.4*pulse(t,41,2));
        float breath=t<47 ? .008F*(1+(float)Math.sin(t*.29))*(1-t/47F) : 0;
        float settle=(float)Math.clamp((t-37)/10,0,1);
        pose.pushPose();
        pose.translate(-.47,1.055+.056*jolt+breath,0);
        pose.mulPose(Axis.YP.rotationDegrees(90));
        pose.mulPose(Axis.XP.rotationDegrees(90));
        patient.head.y=-.56F;
        patient.head.xRot=.14F-jolt*.155F;
        patient.head.yRot=.08F+settle*.185F-jolt*.19F;
        patient.head.zRot=.03F+jolt*.068F;
        patient.body.xRot=.116F+jolt*.091F;
        patient.leftArm.xRot=-.23F-jolt*.56F+settle*.18F;
        patient.rightArm.xRot=-.145F-jolt*.36F+settle*.1F;
        patient.leftArm.zRot=-.19F+.10F*jolt;
        patient.rightArm.zRot=.14F+.09F*jolt;
        patient.hat.copyFrom(patient.head);
        patient.jacket.copyFrom(patient.body);
        patient.leftSleeve.copyFrom(patient.leftArm);
        patient.rightSleeve.copyFrom(patient.rightArm);
        patient.leftLeg.visible=patient.rightLeg.visible=patient.leftPants.visible=patient.rightPants.visible=false;
        var skin=SAOModMain.rl("textures/entity/avatar/hospital_patient.png");
        patient.renderToBuffer(pose,props.getBuffer(RenderType.entityCutoutNoCull(skin)),
                LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY);
        // Use the registered helmet and the same GeckoLib armour model as equipment.
        var viewer=Minecraft.getInstance().player;
        if(viewer!=null) {
            if(headset==null) headset=new com.saofulldive.client.renderer.item.NerveGearArmorRenderer();
            if(gear==null) gear=new net.minecraft.world.item.ItemStack(com.saofulldive.core.registry.ModItems.NERVE_GEAR.get());
            headset.prepForRender(viewer,gear,net.minecraft.world.entity.EquipmentSlot.HEAD,patient,props,0,0,0,0,0);
            headset.renderToBuffer(pose,null,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY,0xffffffff);
        }
        pose.popPose();
        monitor(t);
    }
    private static double pulse(double t,double peak,double spread) {
        double d=(t-peak)/spread;
        return Math.exp(-d*d);
    }
    private void monitor(float t) {
        block(Blocks.IRON_BLOCK,-1.67,0,-.99,.11,1.55,.12);
        block(Blocks.SMOOTH_QUARTZ,-2.045,1.19,-1.08,1.17,.865,.235);
        block(Blocks.POLISHED_BLACKSTONE,-2.005,1.24,-.842,1.09,.767,.034);
        wall(-1.982,1.274,-.939,1.978,-.804,0x07191d,0x071b25);
        for(int i=1;i<21;i++)ray(-1.984+i*.05,1.28,-1.984+i*.05,1.97,-.8,.0013,0x163336);
        for(int i=1;i<14;i++)ray(-1.98,1.277+i*.05,-.94,1.277+i*.05,-.8,.0013,0x163336);
        double y=1.621;
        for(int i=0;i<136;i++) {
            double at=t-(135-i)*.178, p=at-12*Math.floor(at/12);
            double a=at<15 ? .04*pulse(p,1,1)+.151*pulse(p,4,.36)-.094*pulse(p,4.8,.51)+.037*pulse(p,8,1)
                    : at<45 ? Math.sin(at*3)*.116+Math.sin(at*1.46)*.076 : 0;
            double x=-1.974+i*.00746;
            ray(x,y,x+.0075,1.621+a,-.794,.004,0x68fbd8);
            y=1.621+a;
        }
        label("ECG",-1.94,1.928,-.78,.008F,0xff92dfce);
        label(t>=45?"--":"HR",-1.17,1.928,-.78,.009F,0xff92dfce);
        if(t>=45)label("CARDIAC ARREST",-1.901,1.493,-.78,.0095F,0xffff8f82);
    }
    private void hills(float t) {
        // See across the plateaus from the pavilion. At distance only the exposed strata are drawn.
        wall(-128,-64,128,0,-39,0xa4b4b5,0xffdfa6);
        wall(-128,0,128,11,-39,0xffdfa6,0xe89d83);
        wall(-128,11,128,68,-39,0xe89d83,0x566d9a);
        for(int side:new int[]{-1,1}) {
            int x=side*43;
            vertex(x,-40,28,0xffe3ac);vertex(x,-40,-40,0xffe3ac);
            vertex(x,60,-40,0x616e95);vertex(x,60,28,0x616e95);
        }
        disk(-10.8,7.5,-38,3.33,0xffdf9c);
        disk(-10.8,7.5,-37.95,2.92,0xfffbd1);
        for(int i=0;i<41;i++) {
            double x=(i*6.31+t*.006)%110-55, y=4.5+Math.sin(i*15)+i%7*2.4;
            wall(x,y,x+5+Math.cos(i)*3,y+.23,-37.4,0xffdfbc,0xfbd6b6);
        }
        for(int k=-8;k<=8;k++) {
            double x=8.6*k;
            mesa(x,1.6+Math.cos(k*33)*1.68,-33,3.42,0xbd9483,0xbac38b);
            if(k!=0)mesa(x*.81,-.82+Math.sin(k*36)*2.12,-24,3.02,0x996b60,0x98b069);
        }
        // Lower ring of Urbus with its houses embedded in the mountain and a gate tower.
        mesa(-.7,-2.38,-19,5.74,0x9a7056,0x85a74d);
        for(int i=0;i<14;i++) {
            double x=-5.56+i*.748, y=-2.38, z=-18+Math.cos(i*1.92)*1.13;
            double h=.52+(i%4)*.167;
            block(Blocks.SMOOTH_SANDSTONE,x,y,z,.72,h,.79);
            block(Blocks.RED_TERRACOTTA,x-.05,y+h,z-.06,.82,.17,.91);
            block(Blocks.DARK_OAK_PLANKS,x+.26,y+.2,z+.796,.13,.23,.03);
        }
        for(double x:new double[]{-2.7,-.84}){
            block(Blocks.SANDSTONE,x,-2.4,-16.2,.82,2.33,.92);
            block(Blocks.CUT_SANDSTONE,x-.1,-.12,-16.25,1.02,.26,1.02);
            block(Blocks.OXIDIZED_COPPER,x,.14,-16.16,.82,.42,.82);
        }
        block(Blocks.SMOOTH_SANDSTONE,-2,-.8,-16.08,1.36,.37,.72);
        mesa(-10,.38,-13,3.9,0x835439,0x849e3b);
        mesa(10,1.39,-14,4.6,0x775340,0x8bad46);
        for(int i=0;i<5;i++) {
            double x=-13+t*.004+i*1.3,y=4+Math.sin(i*.5)+Math.sin(t*.025+i)*.16;
            double wing=.09+.13*Math.sin(t*.21+i);
            ray(x-.26,y+wing,x,y,-21,.024,0x584755);
            ray(x,y,x+.26,y+wing,-21,.024,0x584755);
        }
        // Local Minecraft blocks, stepped turf, a narrow descending path and flowers.
        for(int x=-10;x<=9;x++) {
            int edge=x<-3?-4:x>3?-5:-3;
            for(int z=edge;z<=5;z++) {
                boolean path=(z>=0 && z<=1 && x>=3) || (x<-6 && z==0);
                block(path?Blocks.DIRT_PATH:Blocks.GRASS_BLOCK,x,-1,z);
                int hash=Math.floorMod(x*717+z*193+x*z*9,43);
                if(!path && z!=0 && z!=-1 && (z<0 || z==2 && Math.abs(x)>3)) {
                    if(hash<21)block(Blocks.SHORT_GRASS,x,0,z);
                    else if(hash<24)block(hash==21?Blocks.DANDELION:Blocks.OXEYE_DAISY,x,0,z);
                }
            }
            block(Blocks.STONE,x,-4,edge,1,3,1);
        }
        for(int i=0;i<8;i++){
            block(Blocks.STONE_BRICKS,-2-i,-.95-i*.5,-5,1,.88,2);
            block(Blocks.ANDESITE,-2-i,-6,-5,1,5-i*.5,1);
        }
        // A freestanding stone doorway matching the little entrance on the manga's ridge.
        for(int i=0;i<5;i++){
            block(Blocks.CHISELED_STONE_BRICKS,4.44,i*.68,-2.48,.64,.68,.82);
            block(Blocks.CHISELED_STONE_BRICKS,7.03,i*.68,-2.48,.64,.68,.82);
        }
        block(Blocks.SMOOTH_STONE,4.26,3.4,-2.61,3.6,.4,1.02);
        block(Blocks.STONE_BRICKS,4.06,3.79,-2.71,4,.29,1.23);
        block(Blocks.SMOOTH_QUARTZ,4.36,4.08,-2.65,3.37,.22,1.13);
        block(Blocks.SMOOTH_SANDSTONE,4.7,4.3,-2.58,2.7,.23,1.03);
        block(Blocks.CHISELED_SANDSTONE,5.23,4.53,-2.54,1.67,.23,.89);
        block(Blocks.POLISHED_BLACKSTONE,5.08,0,-2.45,1.95,3.4,.16);
        for(double x:new double[]{5.08,6.09}) {
            block(Blocks.STRIPPED_SPRUCE_WOOD,x,0,-2.27,.94,3.4,.21);
            for(int y=0;y<3;y++)block(Blocks.BIRCH_PLANKS,x+.11,.14+1.1*y,-2.04,.72,.87,.052);
        }
        block(Blocks.SEA_LANTERN,5.97,1.4,-1.95,.21,.32,.13);
    }
    private void mesa(double cx,double y,double z,double r,int rock,int grass) {
        // Strata and tree lines break up the distant silhouettes. No random per-frame jitter.
        for(int j=0;j<6;j++){
            double u=Math.sin(cx*73+j*71.31);
            double x=cx+r*.8*u,d=z-r*.54+.095*j;
            double h=(.32+.27*Math.abs(u))*(z < -20?1.76:1);
            if(z==-19) continue;
            wall(x-.06,y,x+.06,y+h*.76,d,0x6d493e,0x584137);
            wall(x-h*.32,y+h*.5,x+h*.32,y+h*1.11,d+.03,0x51673b,0x84964e);
            wall(x-h*.2,y+h,x+h*.2,y+h*1.29,d+.04,0x819446,0xabba63);
        }
        for(int i=0;i<16;i++){
            double a=i*Math.PI/8,b=(i+1)*Math.PI/8;
            double x=cx+Math.cos(a)*r,u=cx+Math.cos(b)*r,v=z+Math.sin(a)*r,w=z+Math.sin(b)*r;
            int c=rock+(i%3)*0x050302;
            if (i<8) {
                double inset=.16+.21*(1+Math.sin(i*13.25+z));
                double face=Math.min(v,w)+Math.abs(v-w)*.5;
                double start=y-.38-inset;
                double end=start-.75-inset;
                vertex(x,start,v+.015,c-0x0d0704);vertex(u,start,w+.015,c-0x0d0704);
                vertex(u,end,w+.015,c-0x180f0b);vertex(x,end,v+.015,c-0x180f0b);
                for (int j=0;j<3;j++){
                    double f=.14+j*.27;
                    double px=x+(u-x)*f, far=face+(v-w)*(.5-f);
                    double top=y-.15-.25*((i+j)%4), width=r*.044;
                    wall(px-width,top-.52-inset,px+width,top,far+.09,c-0x221608,c-0x0d0805);
                }
            }
            vertex(x,y-.25,v,c);vertex(u,y-.25,w,c);
            vertex(u,y-2.8,w,c-0x130d09);vertex(x,y-2.8,v,c-0x130d09);
            vertex(x,y-2.8,v,c);vertex(u,y-2.8,w,c);
            vertex(u,y-26,w,0xeac58e);vertex(x,y-26,v,0xeac58e);
            vertex(x,y,v,grass);vertex(u,y,w,grass);
            vertex(u,y-.25,w,grass-0x231e12);vertex(x,y-.25,v,grass-0x231e12);
            vertex(cx,y,z,grass);vertex(x,y,v,grass+0x090812);vertex(u,y,w,grass+0x090812);vertex(cx,y,z,grass);
        }
    }

    static void insert(GuiGraphics g, Font font,float t,ClientCinematicManager.ActiveScene s) {
        int w=g.guiWidth(), h=g.guiHeight();
        if (meadow(t) && t<REUNION+124) {
            int y=h/9;
            g.fill(9,y,Math.min(w,205),y+18,0xad101929);
            g.drawString(font,"Tầng 02  /  Vách núi nhìn ra Urbus",15,y+5,0xffffdfa1,false);
        }
        if(chapel(t)) {
            if (t<CHAPEL+106) {
                int y=h/9;
                g.fill(9,y,Math.min(w,211),y+18,0xae110f1d);
                g.drawString(font,"Tolbana  /  Đêm 3 tháng 12",16,y+5,0xfff4d9ae,false);
            }
            if (t>=REGISTER && t<BEATER-5) {
                g.fillGradient(0,0,w/2,h,0xaf060b16,0x93091522);
                int l=w/10,y=h/3;
                g.drawString(font,"AINCRAD",l,y-16,0xffdec494,false);
                for(String name:new String[]{"Asuna","Diavel","Kirito"}) {
                    g.drawString(font,name,l,y,0xffc7d3db,true);
                    if ("Diavel".equals(name)) {
                        int right=l+(int)(Math.clamp((t-REGISTER-12)/16,0,1)*(font.width(name)+7));
                        if(right>l)g.fill(l-2,y+4,right,y+6,0xffffbd9d);
                    }
                    y+=19;
                }
            }
        }
        if (t>=READ_NAME-3 && t<RELEASE) {
            var world=Minecraft.getInstance().level;
            if(world==null || !(world.getEntity(s.targetEntityId) instanceof LivingEntity member)) return;
            float f=Math.clamp((t-READ_NAME+3)/9,0,1);
            int x=15-(int)((1-f)*128), y=h/6;
            int width=Math.min(121,w/3);
            g.fill(x-5,y-6,x+width+6,y+19,0xac101927);
            g.fill(x,y+6,x+width,y+12,0xff36424c);
            g.fill(x,y+6,x+(int)(width*Mth.clamp(member.getHealth()/Math.max(1,member.getMaxHealth()),0,1)),y+12,0xff55d48c);
            g.drawString(font,"Kirito",x,y-4,t>=READ_NAME+38?0xffffdd8b:0xfff2f5f7,true);
            if(t>=READ_NAME+38)g.fill(x-5,y-6,x-3,y+19,0xffffcc61);
        }
    }
}
