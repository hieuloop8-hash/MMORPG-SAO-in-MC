package com.saofulldive.client.cinematic;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

import static com.saofulldive.client.cinematic.ClientCinematicManager.*;
import static com.saofulldive.common.quest.floorone.FloorOneRaidTiming.*;

final class FloorOneRaidScene {
    private record Line(int until,String name,String words) {}
    private static final Line[] FALL = {
            new Line(72,"Kirito","Không phải Talwar — là Nodachi! Diavel-san, lùi lại!"),
            new Line(108,"Kirito","Diavel-san! …Anh cũng là người chơi bản beta sao?"),
            new Line(SHATTER,"Diavel","Xin lỗi… phần còn lại nhờ cậu. Hãy hạ con boss…"),
            new Line(WARD,"",""),
            new Line(WARD+52,"Asuna","Lần đầu tiên mình thấy một người chết."),
            new Line(RETURN-5,"Asuna","Không thể nào… Người ta đâu thể cứ thế mà biến mất.")
    };
    private static final Line[] SWITCH = {
            new Line(28,"Asuna","Tôi giữ bên này. Đổi chỗ đi!"),
            new Line(65,"Kirito","Ừ. Đổi chỗ nào, Asuna!")
    };
    private static final Line[] LEAVE = {
            new Line(SHOUT,"Kibaou","Thắng… rồi…"),
            new Line(ACCUSATION,"Thành viên đội Diavel","Các người hoan hô ai thế hả?! Đáng lẽ người đứng đó phải là Diavel-san!"),
            new Line(156,"Kibaou","Mày biết trước chiêu của nó. Sao mày không nói với Diavel-san?"),
            new Line(REPLY,"Kibaou","Vì muốn giành đòn cuối à? Trả lời đi, đồ beta tester!"),
            new Line(267,"Asuna","Khoan đã! Chúng ta đọc cùng một cuốn cẩm nang mà!"),
            new Line(RUMOR,"Asuna","Khi nó rút katana, người đầu tiên hét lên bảo mọi người chạy là ai?"),
            new Line(CHAPEL,"Một kiếm sĩ","Hay là hắn với con buôn tin Argo thông đồng từ đầu?"),
            new Line(CHAPEL+60,"Argo","Trong số những người chơi bản beta… đã có gần ba trăm người chết."),
            new Line(CHAPEL+111,"Diavel","Vì họ tin mọi thứ vẫn y như hồi thử nghiệm?"),
            new Line(CHAPEL+171,"Argo","Ừ. Mai mà con boss khác trong sách, họ sẽ đổ hết lên đầu bọn tôi."),
            new Line(CHAPEL+218,"Argo","Tôi phát sách. Cứ để tôi chịu."),
            new Line(REGISTER,"Diavel","Không được, Argo. Ngoài cô ra, còn ai chịu nghe cả hai bên?"),
            new Line(REGISTER+52,"Diavel","May mà vẫn còn một người có thể thay tôi."),
            new Line(BEATER,"Diavel","Chỉ huy ư? Không. Người để họ trút giận cơ."),
            new Line(BEATER+46,"Kirito","Cảm ơn cậu, Asuna. Đến đây thôi."),
            new Line(BEATER+102,"Kirito","Ha… Các người định đánh đồng tôi với cả ngàn người chơi thử ấy à?"),
            new Line(BEATER+166,"Kirito","Tôi đã lên những tầng mà họ còn chưa đặt chân tới. Katana à?"),
            new Line(BEATER+223,"Kirito","Tôi giết cả đống quái dùng nó rồi. Argo làm sao biết được."),
            new Line(COLLAR,"Đội tập kích","Thế thì còn hơn cả beta tester… Đồ gian lận! Cheater!"),
            new Line(EQUIP+7,"Một kiếm sĩ","Beater!"),
            new Line(COLLAR+74,"Kirito","Beater à? Nghe hay đấy."),
            new Line(MESSAGE,"Kirito","Tôi đi mở cổng tầng hai đây. Ai muốn theo thì cứ chuẩn bị bỏ mạng đi."),
            new Line(MESSAGE+48,"Agil","Cô biết cậu ta chẳng nghĩ thế thật, đúng chứ?"),
            new Line(MESSAGE+94,"Agil","Thế thì… nhắn hộ tôi một câu nhé."),
            new Line(STAIRS,"Kibaou","Này, đợi đã. Tôi cũng có lời muốn nhắn."),
            new Line(STAIRS+46,"Kibaou","Nhớ nói cho đúng đấy nhé!"),
            new Line(REUNION+47,"",""),
            new Line(REUNION+94,"Kirito","Tôi đã bảo đừng theo tôi mà, Asuna."),
            new Line(REUNION+137,"Asuna","Cậu chỉ bảo phải chuẩn bị bỏ mạng thôi. Tôi chuẩn bị rồi."),
            new Line(REUNION+179,"Asuna","Agil nhắn, lần tới đánh boss, nhất định phải rủ anh ấy."),
            new Line(BOW,"Asuna","Kibaou thì bảo… “Hôm nay tôi nợ cậu. Nhưng đường tôi, tôi vẫn đi!”"),
            new Line(BOW+37,"Asuna","Còn tôi… Tôi xin lỗi!"),
            new Line(BOW+95,"Asuna","Tại tôi lên tiếng mà cuối cùng cậu phải hứng hết…"),
            new Line(BOW+149,"Kirito","Tôi tự chọn mà. Nếu lúc ấy cậu không đứng ra…"),
            new Line(BOW+206,"Kirito","Tôi hét khản cổ, chẳng ai nghe. Cậu vừa lên tiếng, cả đội đã quay lại."),
            new Line(BOW+273,"Kirito","Nếu có người cậu tin mời vào guild thì cứ nhận đi. Đi một mình khó lắm."),
            new Line(BOW+318,"Asuna","Chưa đâu. Tôi còn một người muốn đuổi kịp cơ."),
            new Line(THANKS,"Asuna","Mà người đó… đang đứng ngay trước mặt tôi."),
            new Line(THANKS+50,"Asuna","Cảm ơn cậu. Vì tất cả những gì cậu đã làm cho tôi."),
            new Line(THANKS+99,"Kirito","À… chuyện kem phết bánh mì với cái bồn tắm ấy hả?"),
            new Line(NAMES,"Asuna","Đâu phải! …Ừ thì, cả hai chuyện đó nữa."),
            new Line(NAMES+61,"Asuna","Vẫn còn một chuyện. Cậu chưa tự giới thiệu tên với tôi lần nào đấy."),
            new Line(NAMES+111,"Asuna","Lần đầu cậu gọi tên tôi ấy… Cậu mua tin của Argo à?"),
            new Line(NAMES+162,"Kirito","Hả? Khoan… Đây là lần đầu cậu ghép tổ với người khác à?"),
            new Line(READ_NAME,"Kirito","Nhìn lên góc trái đi. Tên tôi ở ngay trên thanh máu ấy."),
            new Line(READ_NAME+47,"Kirito","Đừng quay đầu. Nó cũng chạy theo đấy. Chỉ liếc mắt thôi."),
            new Line(READ_NAME+75,"Asuna","A… Kirito-kun?"),
            new Line(RELEASE+6,"",""),
            new Line(RELEASE+49,"Kirito","Á! …Ở đây phong cảnh đẹp thật đấy nhỉ?!"),
            new Line(RELEASE+90,"Asuna","Phì… Ha ha! Cậu đúng là…"),
            new Line(RELEASE+144,"Asuna","Lần tới kể tôi nghe cậu đưa tôi ra khỏi mê cung thế nào nhé."),
            new Line(GOODBYE,"Kirito","Ừ. Hứa đấy."),
            new Line(GOODBYE+53,"Kirito","Hẹn gặp lại, Asuna. Tôi đi trước đây."),
            new Line(GOODBYE+104,"Asuna","Ừ. Tôi sẽ đuổi kịp cậu, Kirito-kun."),
            new Line(GOODBYE+149,"Asuna","…Agil-san?! Anh nghe từ bao giờ thế?"),
            new Line(END-65,"Agil","Tôi có thấy gì đâu! Argo còn dặn tôi đừng có xen vào…"),
            new Line(END-12,"Asuna","Agil-san! Đừng bán tin này cho Argo-san! Tôi trả gấp đôi!")
    };
    static boolean handles(ActiveScene s) {
        return "f1_diavel".equals(s.bossKey) || "f1_switch".equals(s.bossKey) || "f1_departure".equals(s.bossKey);
    }
    static CameraShot camera(ActiveScene s, BlockGetter level, Entity viewer, Vec3 home, float partial) {
        float clock = s.elapsed(partial);
        boolean fall = s.bossKey.equals("f1_diavel"), leaving = s.bossKey.equals("f1_departure");
        float t = fall ? clock + IMPACT : clock;
        Entity e = viewer.level().getEntity(s.targetEntityId);
        Vec3 feet = e == null ? new Vec3(s.anchorX,s.anchorY,s.anchorZ) : e.getPosition(partial);
        if (fall && t >= WARD) {
            float age=t-WARD;
            var base=FloorOneMemories.terrace();
            // Room, then the bedside monitor. Keep a little of the bed in the second frame.
            Vec3 eye=age<60 ? base.add(1.54-age*.016,2.42-age*.008,3.42-age*.014)
                    : base.add(-.48-(age-60)*.009,1.96,1.18-(age-60)*.013);
            Vec3 focus=age<60 ? base.add(-.15,1.21,0) : base.add(-1.47,1.68,-.73);
            return lookFrom(eye,focus);
        }
        if (fall && t>=145 && e==null && s.lastComputedShot!=null) return s.lastComputedShot;

        Vec3 offset;
        double height = 1.28;
        if (fall) {
            // Keep the opening angle on the open side of the arena. Use the fixed shot
            // anchor, not the moving actor, to avoid a camera flip during knockback.
            double side = s.anchorX > 16 ? -1 : 1;
            double sideZ = "north".equals(s.extraInfo) ? -1 : 1;
            offset = t<59 ? new Vec3(side*(5.6-t*.018),1.4,1.8*sideZ)
                    : new Vec3(.25,.4,sideZ*(3.35-(t-59)*.006));
            height = t<59 ? 1.6 : .88;
            if(t>=59) feet=feet.add(-.66,0,0);
        } else if (leaving) {
            if (chapel(t)) {
                var door=com.saofulldive.common.world.dimension.LabyrinthPocketArchitect.getVictoryDoorPos(1);
                feet=Vec3.atBottomCenterOf(door.offset(7,0,14));
                double move=(t-CHAPEL)/(BEATER-CHAPEL);
                if(t<CHAPEL+111) {
                    offset=new Vec3(-.4+move,.17,3.6-move*1.7);
                } else if(t<CHAPEL+218) {
                    feet=feet.add(.85,0,0);
                    offset=new Vec3(-.82,.24,1.91-move*.43);
                } else {
                    feet=feet.add(-.85,0,0);
                    offset=new Vec3(.74,.14,2.58-move*.89);
                }
            } else if (t < SHOUT) {
                feet = feet.add(.72,0,0);
                offset = new Vec3(-.10,.26,3.05-.011*t);
            } else if (t < ACCUSATION) {
                // The first shout is from the crowd, before Kibaou steps in.
                feet = feet.add(.72,0,0);
                offset = new Vec3(.05,.18,2.62+.014*(t-SHOUT));
            } else if (t < REPLY) {
                feet = feet.add(-2,-1,3);
                offset = new Vec3(1.3,.68,-2.9+.008*(t-ACCUSATION));
            } else if (t < BEATER) {
                feet = feet.add(1.36,0,0);
                offset = new Vec3(-1.22,.36,2.72-.005*(t-REPLY));
            } else if (t < MESSAGE) {
                double progress=(t-BEATER)/(MESSAGE-BEATER);
                offset = new Vec3(-.87+1.1*progress,.35,2.7+.42*progress);
            } else if (t >= MESSAGE+94 && t < STAIRS) {
                feet=feet.add(-2,-1,3);
                offset=new Vec3(1.36,.6,-2.6);
            } else if (t < STAIRS) {
                feet=feet.add(-3,-2,5);
                // Kibaou stands one block east, two blocks closer to the landing.
                // Frame Agil over the empty west side of the aisle.
                offset=new Vec3(-.68,.72,-2.72+.005*(t-MESSAGE));
            } else if (t < REUNION) {
                var door=com.saofulldive.common.world.dimension.LabyrinthPocketArchitect.getVictoryDoorPos(1);
                var summit=com.saofulldive.common.world.dimension.LabyrinthPocketArchitect.getNorthExitPortalPos(1);
                double step=ascent(t-3,door.getZ()-2-summit.getZ()-SUMMIT_GAP);
                double pullBack=Math.clamp((t-PUSH)/62,0,1);
                pullBack=pullBack*pullBack*(3-2*pullBack);
                offset=new Vec3(1.45*(1-pullBack),.72,4.3+2.6*pullBack);
                height+=1.6*pullBack;
                feet=new Vec3(door.getX()+.5,door.getY()+Math.clamp(step-1,0,summit.getY()-door.getY()),door.getZ()-1.5-step);
            } else if (t < REUNION+WALK_IN) {
                double u=(t-REUNION)/WALK_IN;
                feet=FloorOneMemories.terrace().add(1.9-u,0,0);
                height=1.01;
                offset=new Vec3(-1.06+u,.7+1.85*(1-u),6.36-2.17*u);
            } else if (t < GOODBYE+26) {
                feet=FloorOneMemories.terrace();
                double gap=partnerGap(t);
                feet=feet.add(gap*.5,0,0);
                if (t<BOW+95) {
                    double progress=(t-REUNION-WALK_IN)/(BOW+95-REUNION-WALK_IN);
                    offset=new Vec3(-.32+.46*progress,.12,3.87-1.14*progress);
                    height=1.11;
                } else if(t<READ_NAME-7) {
                    boolean listen=t<BOW+273 || (t>=THANKS+50 && t<THANKS+99);
                    double side=listen ? 1 : -1;
                    feet=feet.add(-side*.39,0,0);
                    height=1.46;
                    offset=new Vec3(side*1.08,.10,1.96+.09*Math.sin(t*.019));
                } else if(t<RELEASE+12) {
                    height=1.46;
                    // See the eyes over Kirito's sleeve when she glances at the party bar.
                    feet=feet.add(.16,.065,0);
                    offset=new Vec3(-.99,1.13,1.8-.0025*(t-READ_NAME));
                } else {
                    offset=new Vec3(.16,.18,2.85+.003*(t-RELEASE));
                }
            } else if (t < AGIL) {
                feet=FloorOneMemories.terrace().add(-2.94*walkOut(t),0,0);
                offset=new Vec3(.6,1.37,5.22+walkOut(t)*2.65);
            } else {
                feet=FloorOneMemories.terrace().add(2.64,0,-.26);
                offset=new Vec3(-.96,.54,3.66-(t-AGIL)*.006);
            }
        } else {
            offset = new Vec3(4.65-.022*t,.84,1.7);
            height = 1.54;
        }
        if (leaving && "terrace".equals(s.extraInfo)) {
            // Turn the reverse shot towards the southern valley on the live Aincrad map.
            Vec3 delta=feet.subtract(FloorOneMemories.terrace());
            feet=Vec3.atBottomCenterOf(com.saofulldive.common.world.dimension.FloorTwoLanding.STAGE)
                    .add(-delta.x,delta.y,-delta.z);
            offset=offset.multiply(-1,1,-1);
            if (t < REUNION+WALK_IN) {
                // Establish the open gate behind Asuna, then cut to the viewpoint over the valley.
                double u = (t-REUNION)/WALK_IN;
                feet = Vec3.atBottomCenterOf(com.saofulldive.common.world.dimension.FloorTwoLanding.DOOR)
                        .add(1.4+1.8*u,0,2+1.8*u);
                height = 2.9-1.8*u;
                offset = new Vec3(1.4-u,1.1-.75*u,10.6-5.7*u);
            }
        }
        Vec3 look = feet.add(0,height,0);
        Vec3 pos = clipCameraFromFocus(level,viewer,look,look.add(offset));
        double back=Mth.clamp((clock-s.durationTicks+13)/13,0,1);
        Vec3 view = pos.lerp(home,back*back*(3-2*back));
        return lookFrom(view,look);
    }
    private static CameraShot lookFrom(Vec3 view,Vec3 look) {
        Vec3 dir = look.subtract(view);
        return new CameraShot(view, (float)Math.toDegrees(Math.atan2(-dir.x,dir.z)),
                (float)-Math.toDegrees(Math.atan2(dir.y,dir.horizontalDistance())),0,true);
    }
    static void draw(GuiGraphics g, Font font,ActiveScene s,float t,float envelope) {
        int w=g.guiWidth(), h=g.guiHeight(), bar=(int)(Math.max(16,h*.085F)*envelope);
        if ("f1_diavel".equals(s.bossKey)) {
            t+=IMPACT;
            if(t>=WARD && t<WARD+5)g.fill(0,0,w,h,((int)(250*(1-(t-WARD)/5))<<24)|0xe8faff);
            if(t>RETURN-7)g.fill(0,0,w,h,((int)(250*Math.clamp((t-RETURN+7)/7,0,1))<<24)|0x090d10);
        }
        if ("f1_departure".equals(s.bossKey)) FloorOneMemories.insert(g,font,t,s);
        float cut = Math.min(Math.min(Math.abs(t-REUNION),Math.abs(t-STAIRS)),
                Math.min(Math.abs(t-CHAPEL),Math.abs(t-BEATER)));
        if (s.bossKey.equals("f1_departure") && (t>END-23 || cut<7)) {
            float fade=t>END-23 ? Mth.clamp((t-END+23)/11,0,1) : 1-cut/7;
            g.fill(0,0,w,h,((int)(255*fade)<<24)|0x080b0e);
        }
        g.fill(0,0,w,bar,0xff080b0e);
        g.fill(0,h-bar,w,h,0xff080b0e);
        var script=s.bossKey.equals("f1_diavel")?FALL:s.bossKey.equals("f1_switch")?SWITCH:LEAVE;
        for (var line:script) if(t<line.until) {
            if(line.words.isEmpty()) break;
            var lines=font.split(Component.literal(line.words),Math.min(360,w-32));
            int y=h-Math.max(18,h/12)-lines.size()*11-6;
            g.fillGradient(0,y-38,w,h,0x00050810,0xf7080d18);
            g.drawCenteredString(font,line.name,w/2,y-14,0xffffca66);
            for (var piece:lines) {
                g.drawString(font,piece,(w-font.width(piece))/2,y,0xfff8fafc,true);
                y+=11;
            }
            break;
        }
    }
}
