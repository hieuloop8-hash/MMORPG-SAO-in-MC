package com.saofulldive.client.compat.cinematic;

import java.util.List;

import static java.lang.Math.*;

/** Input and animation in the gate plane's logical pixels. All timers use Scene.clock() in seconds. */
final class AincradOrbit {
    static final float HALF_W = 220, HALF_H = 160, DX = 105, DY = -8, R = 70;
    static final double STEP = PI / 5;
    static final int FLOORS = 100;
    static final String[] NUMBERS = new String[FLOORS + 1];
    static {
        for (int i = 1; i <= FLOORS; i++) NUMBERS[i] = (i < 10 ? "0" : "") + i;
    }

    enum Page { TOWER, DIAL, MAP }
    enum State { LOCKED, UNCHARTED, EMPTY, READY }
    enum Target { NONE, BACK, EXIT, CASTLE, NUMBER, GO, NEXT, PREV, NODE, RIM, CORE, PIN, MAP, PLUS, MINUS, TRAVEL }

    // Index in this list is always the server menu button ID, even if most destinations are hidden.
    record Gate(int floor, String id, String name, String region, String tile, float x, float y) {
        String pinName() {
            return switch (tile) {
                case "beginnings" -> "Khởi Nguyên";
                case "horunka" -> "Horunka";
                case "tolbana" -> "Tolbana";
                case "urbus" -> "Urbus";
                case "taran" -> "Taran";
                case "zumfut" -> "Zumfut";
                case "dessel" -> "Dessel";
                default -> name;
            };
        }
    }
    final List<Gate> gates;
    private final boolean[] unlocked = new boolean[FLOORS + 1];
    private final boolean[] known;
    private final int[] count = new int[FLOORS + 1];
    final int[] visible = new int[FLOORS + 1];
    Page page = Page.TOWER;
    Target hover = Target.NONE;
    int arg = -1, here = -1, origin = 1, focus = 1, selected = -1, oldFocus = 1;
    float mx, my, centerX, centerY, zoom = 1;
    boolean cursor;
    double yaw = .11, turn = 1, dial, map, now, denied = -10, changeAt = -10;
    String input = "";
    private double last = -1, dialTime, mapTime, turnTime, turnFrom, turnTo = 1, duration, pending = -1;
    private Target pressed = Target.NONE;
    private int pressedArg, dragFloor;
    private float startX, startY, panX, panY;
    private double dragAngle, rotation, dragYaw;
    private boolean dragged, quick;

    AincradOrbit(List<Gate> gates) {
        this.gates = List.copyOf(gates);
        known = new boolean[gates.size()];
        for (Gate g : gates) count[g.floor()]++;
    }

    void sync(int floor, String id, java.util.function.IntPredicate open,
              java.util.function.IntPredicate canVisit) {
        origin = clamp(floor, 1, FLOORS);
        here = -1;
        java.util.Arrays.fill(visible, 0);
        for (int n = 1; n <= FLOORS; n++) unlocked[n] = open.test(n);
        for (int i = 0; i < gates.size(); i++) {
            Gate g = gates.get(i);
            if (g.id().equalsIgnoreCase(id)) here = i;
            known[i] = unlocked[g.floor()] && canVisit.test(i);
            if (known[i]) visible[g.floor()]++;
        }
        if (page == Page.MAP && state(focus) != State.READY) {
            map = mapTime = 0;
            back();
        }
        if (selected >= 0 && !onMap(selected)) selected = -1;
    }

    State state(int n) {
        if (!unlocked[n]) return State.LOCKED;
        if (count[n] == 0) return State.EMPTY;
        return visible[n] > 0 ? State.READY : State.UNCHARTED;
    }

    boolean onMap(int index) {
        return index >= 0 && index < known.length && known[index] && gates.get(index).floor() == focus;
    }

    static double ease(double v) {
        v = clamp(v, 0, 1);
        return v * v * (3 - 2 * v);
    }

    int first() { return (focus - 1) / 10 * 10 + 1; }
    float radius() { return 140 * zoom; }
    float pinX(Gate g) { return (g.x() - centerX) * radius(); }
    float pinY(Gate g) { return (g.y() - centerY) * radius() - 4; }
    boolean shown(Gate g) {
        float x = pinX(g), y = pinY(g);
        return abs(x) < 204 && y > -108 && y < 103 && !(x > 175 && y < 0);
    }

    float nodeX(int n) { return DX + R * (float) sin((n - turn) * STEP); }
    float nodeY(int n) { return DY - R * .937f * (float) cos((n - turn) * STEP); }
    boolean ready() {
        return switch (page) {
            case TOWER -> dial == 0;
            case DIAL -> dial >= .98 && map == 0;
            case MAP -> map >= .98;
        };
    }

    void advance(double clock) {
        double dt = last < 0 ? 0 : clamp(clock - last, 0, .08);
        now = last = clock;
        // Reverse from the current phase. No spring overshoot, no frame-count dependency.
        mapTime = clamp(mapTime + (page == Page.MAP ? dt : -dt) / .76, 0, 1);
        dialTime = clamp(dialTime + (page == Page.TOWER ? -dt : dt) / .67, 0, 1);
        dial = ease(dialTime);
        map = ease(mapTime);
        if (page == Page.TOWER && pressed != Target.CASTLE) yaw += .118 * dt * (1 - dial);
        if (duration > 0) {
            double p = (clock - turnTime) / duration;
            turn = turnFrom + (turnTo - turnFrom) * ease(p);
            if (p >= 1) duration = 0;
        }
        if (pending >= 0 && clock >= pending) openMap();
    }

    private void spin(double end, double seconds) {
        turnTime = now;
        turnFrom = turn;
        turnTo = end;
        duration = seconds;
        if (seconds == 0) turn = end;
    }

    void point(int n) {
        pending = -1;
        n = clamp(n, 1, FLOORS);
        if (n == focus) return;
        oldFocus = focus;
        focus = n;
        changeAt = now;
        double d = n - turn;
        if (abs(d) > 5) d -= round(d / 10) * 10;
        // A decade jump has the same top slot. Rotate in the new set without a full revolution.
        if (abs(d) < .001) turn -= copySign(1.65, n - oldFocus);
        spin(n - 10 * round((n - turn) / 10), .24 + .031 * abs(d));
    }

    void enter(int n) {
        input = "";
        if (page != Page.DIAL || n < 1 || n > FLOORS) { denied = now; return; }
        point(n);
        if (state(n) != State.READY) { denied = now; return; }
        if (duration > 0) pending = turnTime + duration;
        else openMap();
    }

    private void openMap() {
        pending = -1;
        if (page != Page.DIAL || state(focus) != State.READY) return;
        selected = -1;
        page = Page.MAP;
        centerX = centerY = 0;
        zoom = 1;
        for (int i = 0; i < gates.size(); i++) {
            if (!onMap(i)) continue;
            centerX += gates.get(i).x() / visible[focus];
            centerY += gates.get(i).y() / visible[focus];
        }
        clear();
    }

    void back() {
        pending = -1;
        input = "";
        selected = -1;
        page = page == Page.MAP ? Page.DIAL : Page.TOWER;
        clear();
    }

    private void clear() {
        hover = pressed = Target.NONE;
        cursor = false;
    }

    private void magnify(float factor, float x, float y) {
        float next = clamp(zoom * factor, .68f, 2.65f);
        centerX = clamp(centerX + x / radius() * (1 - zoom / next), -.96f, .96f);
        centerY = clamp(centerY + (y + 4) / radius() * (1 - zoom / next), -.96f, .96f);
        zoom = next;
    }

    void scroll(int step) {
        if (!ready() || pressed != Target.NONE) return;
        input = "";
        if (page == Page.DIAL) point(focus + step);
        if (page == Page.MAP) magnify(step > 0 ? 1.17f : 1 / 1.17f, cursor ? mx : 0, cursor ? my : -4);
    }

    void digit(int digit) {
        if (input.length() == 3 || input.equals("0")) input = "";
        input += digit;
        if (Integer.parseInt(input) > FLOORS) input = "" + digit;
        if (Integer.parseInt(input) > 0) point(Integer.parseInt(input));
    }

    void erase() {
        if (input.isEmpty()) return;
        input = input.substring(0, input.length() - 1);
        if (!input.isEmpty() && Integer.parseInt(input) > 0) point(Integer.parseInt(input));
    }

    void submit() {
        int n = input.isEmpty() ? focus : Integer.parseInt(input);
        if (n == 0) { input = ""; denied = now; return; }
        enter(n);
    }

    void hit(float x, float y) {
        mx = x;
        my = y;
        cursor = abs(x) <= HALF_W && abs(y) <= HALF_H;
        hover = Target.NONE;
        arg = -1;
        if (!cursor || !ready()) return;
        if (x < -180 && y < -121) {
            hover = page == Page.TOWER ? Target.EXIT : Target.BACK;
        } else if (page == Page.TOWER) {
            if (abs(x) < 137 && abs(y) < 143) hover = Target.CASTLE;
        } else if (page == Page.DIAL) {
            if (x > 112 && y < -121) hover = x < 181 ? Target.NUMBER : Target.GO;
            else if (abs(y - 106) < 16 && abs(abs(x - DX) - 47) < 19) hover = x < DX ? Target.PREV : Target.NEXT;
            else if (hypot(x - DX, y - DY) < 36) hover = Target.CORE;
            else if (x < 16 && abs(x + 98) <= 120) {
                int n = AincradSpire.pick(x + 98, y + 5, 236);
                if (n != 0) { hover = Target.NODE; arg = n; }
            } else if (hypot(x - DX, y - DY) < 96) {
                hover = Target.RIM;
                for (int n = first(); n < first() + 10; n++) {
                    if (hypot(x - nodeX(n), y - nodeY(n)) <= 17) {
                        hover = Target.NODE; arg = n; break;
                    }
                }
            }
        } else if (x > 86 && y > 120 && selected >= 0 && here != selected) {
            hover = Target.TRAVEL;
        } else if (x > 177 && y > -97 && y < -30) {
            hover = y < -63 ? Target.PLUS : Target.MINUS;
        } else if (y >= -120 && y <= 118) {
            hover = Target.MAP;
            for (int i = 0; i < gates.size(); i++) {
                Gate g = gates.get(i);
                if (onMap(i) && shown(g) && hypot(x - pinX(g), y - pinY(g)) < 13) {
                    hover = Target.PIN; arg = i; break;
                }
            }
        }
    }

    void press(boolean shift) {
        if (!ready()) return;
        pressed = hover;
        pressedArg = arg;
        startX = mx; startY = my;
        panX = centerX; panY = centerY;
        quick = shift;
        dragged = false;
        dragYaw = yaw;
        dragFloor = focus;
        dragAngle = atan2(mx - DX, (DY - my) / .937);
        rotation = 0;
        pending = -1;
    }

    void drag(float x, float y) {
        if (pressed == Target.NONE || (!dragged && hypot(x - startX, y - startY) < 3)) return;
        dragged = true;
        if (pressed == Target.CASTLE) yaw = dragYaw + (x - startX) * .014;
        if (pressed == Target.MAP || pressed == Target.PIN) {
            centerX = clamp(panX - (x - startX) / radius(), -.96f, .96f);
            centerY = clamp(panY - (y - startY) / radius(), -.96f, .96f);
        }
        if (pressed == Target.RIM || (pressed == Target.NODE && startX > 16)) {
            double angle = atan2(x - DX, (DY - y) / .937);
            rotation += IEEEremainder(angle - dragAngle, 2 * PI);
            dragAngle = angle;
            double value = clamp(dragFloor - rotation / STEP, 1, FLOORS);
            input = "";
            point((int) round(value));
            spin(value, 0);
        }
    }

    /** Returns a global gate index for an explicit travel request, otherwise -1. */
    int release() {
        Target action = pressed;
        pressed = Target.NONE;
        if (dragged) {
            if (page == Page.DIAL) spin(focus, .16);
            return -1;
        }
        if (action == Target.NONE || !cursor || !ready()) return -1;
        if (action != hover && action != Target.NODE) return -1;
        switch (action) {
            case CASTLE -> {
                page = Page.DIAL;
                focus = oldFocus = origin;
                spin(focus, 0);
            }
            case BACK -> back();
            case PREV, NEXT -> { input = ""; point(focus + (action == Target.NEXT ? 10 : -10)); }
            case NODE -> enter(pressedArg);
            case CORE, GO -> submit();
            case NUMBER -> input = "";
            case PIN -> {
                if (!onMap(pressedArg) || arg != pressedArg) break;
                boolean repeat = selected == arg;
                selected = arg;
                if ((quick || repeat) && here != arg) return arg;
            }
            case MAP -> selected = -1;
            case TRAVEL -> { if (onMap(selected) && selected != here) return selected; }
            case PLUS, MINUS -> magnify(action == Target.PLUS ? 1.24f : 1 / 1.24f, 0, -4);
            default -> {}
        }
        return -1;
    }
}
