package com.saofulldive.client.cinematic;

import com.saofulldive.client.gui.overlay.SystemAlertOverlay;
import com.saofulldive.client.gui.screen.FloorOneConversation;
import com.saofulldive.common.quest.floorone.FloorOneActor;
import com.saofulldive.common.quest.floorone.FloorOneStory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ViewportEvent;
import java.util.Comparator;
import java.util.List;

/** A scene lives exactly as long as this screen. No camera entity, teleport, game mode or option changes. */
public final class FloorOneScene extends Screen {
    private record Beat(String point, String speaker, String text, double distance, double rise, double angle) {}
    private static Beat wide(String id, String place, String text) { return new Beat(id, place, text, 7.4, 2.0, -24); }
    private static Beat close(String id, String text, double angle) {
        return new Beat(id, FloorOneStory.POINTS.get(id).npc(), text, 2.6, .18, angle);
    }
    private static List<Beat> script(String scene) {
        String anchor = scene.substring(scene.indexOf('/') + 1);
        return switch (scene) {
            case "start/A01", "start/A02" -> List.of(
                    wide(anchor, "Thành Khởi Nguyên", "Lại mở menu. Vẫn chẳng có nút đăng xuất."),
                    close("A01", "Này, cậu đây rồi! Gương Cầm Tay vừa trả về mặt thật làm tớ nhận ra ngay giữa đám đông. Cậu vẫn ổn chứ?", 24),
                    close("A02", "Ôi dào, hai người quen nhau ngoài đời à? Minh-kun với cậu mở Menu kết bạn Friend List đi đã, đứng ngơ giữa quảng trường là lạc nữa đấy.", -23));
            case "klein" -> List.of(
                    wide("A03", "Cổng Đông", "Một nhóm người mới đang gọi nhau từ phía cây cầu."),
                    close("A03", "Tôi không thể để bạn bè lại đây. Cậu đi trước nhé, gặp lại ở thị trấn sau!", -18));
            case "medicine" -> List.of(
                    wide("H02","Horunka","Sau cánh cửa, tiếng ho của một đứa trẻ ngắt quãng."),
                    close("H02", "Agatha đã sốt cả đêm. Nếu ra rừng, tìm giúp tôi một noãn cây có hoa được không?", 17));
            case "road/H06" -> List.of(
                    close("H06", "Cẩn thận, cây có quả sẽ kéo cả bầy tới. Nhìn kỹ trước khi ra đòn.", 24),
                    close("H06", "Tôi chỉ đi đến cổng thôi. Chúc cậu tìm được thứ cần tìm.", -15));
            case "road/W07" -> List.of(
                    close("W07", "Mình tưởng bánh ở đây lúc nào cũng cứng như đá.", -16),
                    close("W07", "Để dành cho người chưa về nữa nhé. Hôm nay đường xuống tháp rất đông.", 27));
            case "bread" -> List.of(
                    wide("W01", "Tolbana", "Người mang khiên và người vác giáo đều đang đi về phía nhà hát."),
                    close("W01", "Còn một khay chưa có ai nhận. Cậu mang tin của tổ nào đến thế?", 15));
            case "hall" -> List.of(
                    wide("W02", "Đấu trường Tolbana", "Một tháng sau ngày bị kẹt. Lần đầu tiên có người tìm thấy cửa phòng boss."),
                    close("W02", "Tôi là Diavel. Có ai ở đây từng nhìn thấy cái tên Illfang trên bản đồ chưa?", -20),
                    new Beat("W02","Diavel","Ngày mai tôi sẽ dẫn tổ đầu tiên vào đó. Ai chưa có tổ, lát nữa ở lại gặp tôi nhé.", 3.8, .43, 29),
                    close("W04", "Khoan! Tính chuyện chia tổ sau đi. Mấy người chơi từ hồi beta đâu rồi?", -26));
            case "argument" -> List.of(
                    close("W04", "Gần hai nghìn người chết rồi! Họ biết chỗ nào có bẫy, sao lúc đó không chịu nói?", 17),
                    close("W03", "Kibaou, anh lật đến trang cuối xem. Bản đồ bẫy này do chính mấy người anh vừa nói vẽ đấy.", -17),
                    close("W03", "Có điều… đây là bản cũ. Từ hồi ấy đến giờ, ai dám chắc mọi thứ vẫn y nguyên?", 21));
            case "pair" -> List.of(
                    new Beat("W05","Hàng ghế cuối", "Các tổ khác đã ghép xong đội hình. Cuối khán đài chỉ còn hai bóng người — một cậu mặc đồ đen và cô gái trùm kín mũ áo choàng.", 4.1, .65, -42),
                    close("W05", "À… Bên cậu cũng chỉ có hai người thôi à? Thiếu người thì không đủ điều kiện vào tổ đột kích đâu.", 27),
                    close("W06", "Nói cho rõ ràng đi, đừng cứ ấp úng thế. …Tôi chỉ cần đủ người để hạ con boss tầng này. Nếu hai cậu không vướng chân thì ghép tổ bốn người đi.", -22),
                    close("W05", "…Đấy, ý Liễu Kiếm-san là vậy. Bọn tôi nhận cánh chặn đám Ruin Kobold Sentinel. Đi chung tới hết trận Illfang thôi, xong rồi ai đi đường nấy.", 13));
            case "camp" -> List.of(
                    wide("L01","Trại tiền tuyến","Trước cửa tháp, những cái tên được đọc lại lần cuối."),
                    close("L01","Có người đi chậm ở phía sau không? Tôi vẫn còn một chiếc cáng trống.", -24));
            case "raid" -> List.of(
                    wide("W02","Trại tiền tuyến","Tiếng khóa giáp lách cách dần lắng xuống. Diavel giơ tay gọi tổ cuối cùng."),
                    close("W02","À, các cậu đây rồi. Tôi còn tưởng mình phải quay về Tolbana tìm người đấy.", -22),
                    close("W04","Lạc ngay ở đây thì đến tối ông cũng chẳng đếm đủ đâu, Agil.", 24),
                    close("L02","Thế ai vừa đứng nhầm hàng hai lần nhỉ?", -18),
                    close("W02","Thôi nào. Đến ngã rẽ trong tháp, các tổ đi theo đường đã đánh dấu. Tôi sẽ đợi ở cửa phòng boss.", 16),
                    close("L02","Nhóm bên này, lại đây tôi ghi tên. Kiểm tra bình máu với tinh thể lần cuối đi nhé.", -21));
            case "end/A01_raid" -> List.of(
                    wide("A01", "Sau trận đánh", "Tiếng chuông báo phá đảo Tầng 1 vang khắp quảng trường. Hai đứa đã kề vai sống sót qua trận Boss đầu tiên."),
                    close("A01", "Lúc con Illfang đổi sang cây trường đao tớ mém ngã ngửa… May mà nhóm tụi mình ghép cặp chung với hai người kia. Giờ cả hai còn nguyên vẹn lên Tầng 2 rồi.", 20));
            case "end/A01" -> List.of(
                    wide("A01", "Sau trận đánh", "Tiếng chuông báo phá đảo Tầng 1 vang khắp quảng trường. Hai đứa đã sống sót qua tháng đầu tiên."),
                    close("A01", "Tên cậu trên Friend List lúc vào tháp cứ mất sóng im bặt làm tớ đứng ngồi không yên… Thấy cậu bước ra nguyên vẹn thế này là đủ rồi.", 20));
            case "end/A02","end/L02","end/W01" -> List.of(
                    wide(anchor,"Sau trận đánh","Những người trở về chẳng ai đứng đúng thứ tự lúc đi."),
                    close(anchor,"Tôi nghe tiếng chuông phía tháp. Cứ đứng đếm mãi, đến lúc thấy cậu thì quên mất đếm tới đâu rồi.", 20));
            default -> List.of();
        };
    }

    private final Screen next;
    private final List<Beat> beats;
    private int index, ticks, elapsed;
    private boolean completeLine, auto = true, alternateSide;
    private FloorOneActor subject;
    private ClientCinematicManager.CameraShot shot;

    private FloorOneScene(Screen next, List<Beat> beats) {
        super(Component.literal("Aincrad · Tầng 1"));
        this.next = next;
        this.beats = beats;
    }
    public static boolean danger(Minecraft mc) {
        return mc.player == null || mc.level == null || !mc.player.isAlive() || mc.player.hurtTime > 0
                || ClientCinematicManager.isActive() || SystemAlertOverlay.isCutsceneActive()
                || !mc.level.getEntitiesOfClass(Monster.class, mc.player.getBoundingBox().inflate(7),
                        m -> m.isAlive() && m.hasLineOfSight(mc.player)).isEmpty();
    }
    public static boolean play(String scene, Screen next) {
        Minecraft mc = Minecraft.getInstance();
        if (danger(mc)) return false;
        var beats = script(scene);
        if (beats.isEmpty()) return false;
        var film = new FloorOneScene(next, beats);
        if (!film.locate(mc)) return false;
        mc.setScreen(film);
        mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, .36f, .93f);
        return true;
    }
    private boolean locate(Minecraft mc) {
        while (index < beats.size()) {
            var beat = beats.get(index);
            subject = mc.level.getEntitiesOfClass(FloorOneActor.class, mc.player.getBoundingBox().inflate(35),
                            a -> !a.isTame() && a.point().equals(beat.point) && a.isAlive()).stream()
                    .min(Comparator.comparingDouble(a -> a.distanceToSqr(mc.player))).orElse(null);
            if (subject != null) return true;
            index++;
        }
        return false;
    }
    public static boolean obstructsSpeaker(Entity entity) {
        if (!(entity instanceof FloorOneActor || entity instanceof net.minecraft.world.entity.player.Player)) return false;
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof FloorOneConversation talk) return talk.obstructsSpeaker(entity);
        if (screen instanceof FloorOneScene scene && scene.shot != null && scene.subject != null && entity != scene.subject)
            return foreground(entity, scene.shot.pos(), scene.subject.getEyePosition());
        return false;
    }

    public static boolean foreground(Entity entity, Vec3 camera, Vec3 focus) {
        var box = entity.getBoundingBox().inflate(.32);
        if (box.contains(camera)) return true;
        // Stop just in front of the speaker, so actors behind them remain in the scene.
        Vec3 end = focus.lerp(camera, .08);
        return box.clip(camera,end).isPresent() || box.clip(camera,end.add(0,-.5,0)).isPresent();
    }

    public static boolean active() {
        var screen = Minecraft.getInstance().screen;
        return screen instanceof FloorOneScene || screen instanceof FloorOneConversation;
    }
    public static float nod(FloorOneActor actor, float time) {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof FloorOneConversation c && c.speaking(actor)) return .046F * Mth.sin(time * .42F);
        if (screen instanceof FloorOneScene s && s.subject == actor && s.ticks < s.duration() - 18)
            return .045f * Mth.sin(time * .46F) + .024f * Mth.sin(time * .23F);
        return 0;
    }
    private int duration() { return Math.max(64, beats.get(index).text.length() + 32); }
    private void advance() {
        index++;
        ticks = 0;
        completeLine = false;
        alternateSide = false;
        shot = null;
        if (!locate(minecraft)) finish();
    }
    @Override public void tick() {
        if (danger(minecraft) || subject == null || subject.isRemoved() || subject.distanceToSqr(minecraft.player) > 40*40) {
            onClose();
            return;
        }
        ticks++;
        if (++elapsed > 1800) { finish(); return; }
        if (auto && ticks >= duration()) advance();
    }
    private void finish() { minecraft.setScreen(next); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (key == 256) { finish(); return true; }
        if (key == 32 || key == 257) { forward(); return true; }
        if (key == 65) { auto = !auto; return true; }
        return super.keyPressed(key, scan, mods);
    }
    private void forward() {
        if (!completeLine && 2*ticks < beats.get(index).text.length()) completeLine = true;
        else advance();
    }
    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button != 0) return false;
        if (y < 28 && x > width - 92) finish();
        else if (y < 28 && x < 96) auto = !auto;
        else forward();
        return true;
    }
    public static ClientCinematicManager.CameraShot camera(BlockGetter level, Entity viewer, float partial, Vec3 originPos) {
        if (Minecraft.getInstance().screen instanceof FloorOneConversation c) return c.camera(level,viewer,partial,originPos);
        if (!(Minecraft.getInstance().screen instanceof FloorOneScene s) || s.subject == null || s.index >= s.beats.size()) return null;
        Beat b = s.beats.get(s.index);
        float t = ClientCinematicManager.smoothstep(Mth.clamp((s.ticks + partial) / s.duration(), 0, 1));
        Vec3 eyes = s.subject.getEyePosition(partial);
        if (!s.alternateSide && b.point.equals("W05") && b.distance > 4) {
            // The pair stand five blocks apart. Frame their actual midpoint from the arena aisle.
            var pair = Minecraft.getInstance().level.getEntitiesOfClass(FloorOneActor.class,
                    s.subject.getBoundingBox().inflate(8), other -> other.point().equals("W06") && !other.isTame());
            if (!pair.isEmpty()) {
                Vec3 mid = eyes.lerp(pair.getFirst().getEyePosition(partial), .5).add(0, -.58, 0);
                Vec3 origin = ClientCinematicManager.clipCameraFromFocus(level,viewer,mid,
                        mid.add(-.8 + t,1.2,-5.4 + .5*t));
                if (origin.distanceToSqr(mid) > 12) {
                    s.shot = new ClientCinematicManager.CameraShot(origin, ClientCinematicManager.yawTo(origin,mid),
                            ClientCinematicManager.pitchTo(origin,mid), 0,true);
                    return s.shot;
                }
            }
        }
        Vec3 focus = eyes.add(0, b.distance > 4 ? -.56 : -.25, 0);
        float yaw = FloorOneStory.POINTS.get(b.point).yaw();
        double sign = Math.signum(b.angle);
        Vec3 dir = Vec3.directionFromRotation(0, (float)(yaw + b.angle + sign * (t - .5) * 11));
        Vec3 want = focus.add(dir.scale(b.distance * (1.07 - .12 * t))).add(0,b.rise * (1.12 - .24 * t),0);
        Vec3 pos = ClientCinematicManager.clipCameraFromFocus(level, viewer, focus, want);
        if (s.alternateSide || pos.distanceToSqr(focus) < 1 || pos.distanceToSqr(viewer.getEyePosition(partial)) < .65) {
            Vec3 alternate = Vec3.directionFromRotation(0, (float)(yaw - b.angle - sign * 12)).scale(2.25);
            Vec3 other = ClientCinematicManager.clipCameraFromFocus(level, viewer, focus, focus.add(alternate).add(0,.35,0));
            if (other.distanceToSqr(focus) >= .55) {
                s.alternateSide = true;
                pos = other;
            }
        }
        if (pos.distanceToSqr(focus) < .45) { s.shot = null; return null; }
        Vec3 look = focus.add(0, b.distance > 4 ? -.26 : -.025, 0);
        s.shot = new ClientCinematicManager.CameraShot(pos, ClientCinematicManager.yawTo(pos,look),
                ClientCinematicManager.pitchTo(pos,look), 0, true);
        return s.shot;
    }
    static boolean align(ViewportEvent.ComputeCameraAngles event) {
        if (Minecraft.getInstance().screen instanceof FloorOneConversation c) return c.align(event);
        if (!(Minecraft.getInstance().screen instanceof FloorOneScene s) || s.shot == null
                || ClientCinematicManager.isActive() || SystemAlertOverlay.isCutsceneActive()) return false;
        event.setYaw(s.shot.yaw()); event.setPitch(s.shot.pitch()); event.setRoll(0);
        return true;
    }
    /** Lay out the complete sentence first. Revealing a word must never recenter earlier letters. */
    public static void drawLines(GuiGraphics g, net.minecraft.client.gui.Font font,
                                 List<net.minecraft.util.FormattedCharSequence> lines, int first, int visible,
                                 int middle, int top, int color, int remaining) {
        for (int i = 0; i < visible && first+i < lines.size() && remaining > 0; i++) {
            var line = lines.get(first+i);
            int left = middle - font.width(line)/2;
            int limit = remaining;
            int[] count = {0};
            line.accept((index,style,codepoint) -> { count[0]++; return true; });
            if (limit >= count[0]) g.drawString(font, line, left, top+12*i, color, true);
            else g.drawString(font, sink -> {
                int[] budget = {limit};
                return line.accept((index,style,codepoint) ->
                        budget[0]-- > 0 && sink.accept(index,style,codepoint));
            }, left, top+12*i, color, true);
            remaining -= count[0];
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        if (index >= beats.size()) return;
        Beat b = beats.get(index);
        int w = Math.min(456,width - 50);
        int count = completeLine ? b.text.length() : Math.min(b.text.length(), ticks * 2);
        var lines = font.split(Component.literal(b.text), w);
        int full = lines.size();
        int bottom = height - Math.max(10, height / 24);
        int base = bottom - 26 - full * 12;
        g.fill(0,0,width,Math.max(22,height/17),0xda080e14);
        g.fillGradient(0,base-33,width,bottom,0x00040b13,0xf009121b);
        g.fill(0,bottom,width,height,0xee080e14);
        g.drawString(font,auto ? "[A]  Tự động" : "[A]  Thủ công",12,7,0xfff1e6cb,true);
        g.drawString(font,"Bỏ qua  [Esc]",width-12-font.width("Bỏ qua  [Esc]"),7,0xfff1e6cb,true);
        g.drawCenteredString(font,b.speaker,width/2,base,0xffffd382);
        g.fill(width/2 - w/2,base+12,width/2 + w/2,base+13,0x82dca760);
        drawLines(g,font,lines,0,full,width/2,base+18,0xfff8f7ee,count);
        int spacing = 10, middle = width/2-(beats.size()-1)*spacing/2;
        for (int k = 0; k < beats.size(); k++) {
            int x = middle + k*spacing;
            g.fill(x-3,bottom+3,x+3,bottom+5,k == index ? 0xfff7cf7b : 0x88acb7bf);
        }
        if (count == b.text.length()) g.drawString(font,"▼",width-18,bottom-12+(int)(Mth.sin(ticks*.18f)*2),0xffffdb92,true);
        int fade = (int)(Mth.clamp(1-(ticks+partial)/5f,0,1)*205);
        if (fade > 3) g.fill(0,0,width,height,fade << 24);
    }
}
