package org.alkugram.loom;

import android.graphics.ColorFilter;
import android.graphics.PathEffect;
import android.graphics.Shader;
import android.util.LongSparseArray;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * A page as its last update left it, read from the records loom_jni.c writes (put_items, put_item and their helpers).
 * An update brings only the items that changed; the others stay the same objects, with what was made to draw them.
 */
public final class LoomFrame {

    public static final int GROUP = 0, TEXT = 1, IMAGE = 2, PATH = 3, CONTROL = 4, FIELD = 5, CONTENT = 6, SCROLL = 7,
            SCENE = 8;

    public static final int IS_LEAVING = 1, IS_DISABLED = 2, IS_HOVERED = 4, IS_PRESSED = 8, IS_FOCUSED = 16,
            IS_RIGHT_TO_LEFT = 128, IS_LANDING = 256;

    public static final int NO_INDEX = -1;

    public static final class Font {
        public String family;
        public double size;
        public int weight;
        public int flags; // 1 italic, 2 monospaced, 4 even digits

        static Font read(LoomWire.Reader r) {
            Font f = new Font();
            f.family = r.str();
            f.size = r.f64();
            f.weight = r.u32();
            f.flags = r.u32();
            return f;
        }
    }

    public static final class Run {
        public String text;
        public String image;
        public double imageWidth, imageHeight;
        public Font font;
        public int color;
        public int flags; // 1 underline, 2 strikethrough, 4 link, 8 starts link, 16 spoiler
    }

    public static final class Text {
        public long layout;
        public double maxWidth;
        public int align; // 0 start, 1 center, 2 end, 3 natural
        public int truncation; // 0 end, 1 middle, 2 start
        public int maxLines;
        public double lineHeight;
        public double bx, by, bw, bh;
        public boolean rightToLeft;
        public Run[] runs;

        public static Text read(LoomWire.Reader r) {
            Text t = new Text();
            t.layout = r.u64();
            t.maxWidth = r.f64();
            t.align = r.u32();
            t.truncation = r.u32();
            t.maxLines = r.u32();
            t.lineHeight = r.f64();
            t.bx = r.f64();
            t.by = r.f64();
            t.bw = r.f64();
            t.bh = r.f64();
            t.rightToLeft = r.bool();
            int n = r.u32();
            t.runs = new Run[n];
            for (int i = 0; i < n; i++) {
                Run run = new Run();
                run.text = r.str();
                run.image = r.str();
                run.imageWidth = r.f64();
                run.imageHeight = r.f64();
                run.font = Font.read(r);
                run.color = r.u32();
                run.flags = r.u32();
                t.runs[i] = run;
            }
            return t;
        }
    }

    public static final class Image {
        public String name;
        public int fit; // 0 stretch, 1 inside, 2 fill, 3 center
        public int tint;
        public double bx, by, bw, bh;
        ColorFilter filter; // of the tint, made when it is first drawn

        public static Image read(LoomWire.Reader r) {
            Image i = new Image();
            i.name = r.str();
            i.fit = r.u32();
            i.tint = r.u32();
            i.bx = r.f64();
            i.by = r.f64();
            i.bw = r.f64();
            i.bh = r.f64();
            return i;
        }
    }

    public static final class PathData {
        public byte[] steps; // 0 move, 1 line, 2 curve, 3 close
        public double[] points; // x, y pairs
        public boolean evenOdd;
        public int fill, line;
        public double lineWidth;
        public int lineEnd, lineJoin;
        public double lineFrom, lineTo;
    }

    public static final int SWITCH = 0, SLIDER = 1, PROGRESS = 2, SPINNER = 3, SEGMENTS = 4, CHECK_BOX = 5,
            RADIO_BUTTON = 6, COMBO_BOX = 7;

    public static final class Control {
        public int kind;
        public String look;
        public double value;
        public boolean mixed;
        public double min, max, step, ticks;
        public String[] titles;
        public int tint;
        public double bx, by, bw, bh;

        public boolean flips() {
            return kind == SWITCH || kind == CHECK_BOX || kind == RADIO_BUTTON;
        }

        public static Control read(LoomWire.Reader r) {
            Control c = new Control();
            c.kind = r.u32();
            c.look = r.str();
            c.value = r.f64();
            c.mixed = r.bool();
            c.min = r.f64();
            c.max = r.f64();
            c.step = r.f64();
            c.ticks = r.f64();
            int n = r.u32();
            c.titles = new String[n];
            for (int i = 0; i < n; i++) {
                c.titles[i] = r.str();
            }
            c.tint = r.u32();
            c.bx = r.f64();
            c.by = r.f64();
            c.bw = r.f64();
            c.bh = r.f64();
            return c;
        }
    }

    public static final class Field {
        public String text, placeholder, look;
        public Font font;
        public int color;
        public int maxLines, maxLength;
        public boolean secret;
        public double bx, by, bw, bh;

        public static Field read(LoomWire.Reader r) {
            Field f = new Field();
            f.text = r.str();
            f.placeholder = r.str();
            f.look = r.str();
            f.font = Font.read(r);
            f.color = r.u32();
            f.maxLines = r.u32();
            f.maxLength = r.u32();
            f.secret = r.bool();
            f.bx = r.f64();
            f.by = r.f64();
            f.bw = r.f64();
            f.bh = r.f64();
            return f;
        }
    }

    public static final class Content {
        public String name;
        public int tint;
        public double bx, by, bw, bh;

        public static Content read(LoomWire.Reader r) {
            Content c = new Content();
            c.name = r.str();
            c.tint = r.u32();
            c.bx = r.f64();
            c.by = r.f64();
            c.bw = r.f64();
            c.bh = r.f64();
            return c;
        }
    }

    public static final int SCROLL_ACROSS = 1, SCROLL_HIDES_BAR = 2, SCROLL_PAGES = 16;

    public static final class Scroll {
        public int flags;
        public double min, max, readyFrom, readyTo;
        public String look;
    }

    public static final class Style {
        public double opacity, fade;
        public double anchorX, anchorY, offsetX, offsetY, shiftX, shiftY, scaleX, scaleY, growX, growY, rotation;
        public int background;
        public final double[] corners = new double[4];
        public boolean clips, mirrored;
        public String material;
        public double blur;
        public int gradientKind = -1;
        public double gsx, gsy, gex, gey;
        public double[] stopsAt;
        public int[] stopsColor;
        public boolean hasBorder;
        public int borderColor;
        public double borderLeft, borderTop, borderRight, borderBottom, dash, gap, dashStart;
        public boolean hasShadow;
        public int shadowColor;
        public double shadowOpacity, shadowRadius, shadowX, shadowY;

        // Made when the style is first drawn, the shader for a frame of this size.
        Shader shader;
        float shaderWidth, shaderHeight;
        PathEffect dashes;

        /** Only a border as wide on every side can be dashed. */
        public boolean evenBorder() {
            return borderLeft == borderTop && borderLeft == borderRight && borderLeft == borderBottom;
        }

        static Style read(LoomWire.Reader r) {
            if (!r.bool()) {
                return null;
            }
            Style s = new Style();
            s.opacity = r.f64();
            s.fade = r.f64();
            s.anchorX = r.f64();
            s.anchorY = r.f64();
            s.offsetX = r.f64();
            s.offsetY = r.f64();
            s.shiftX = r.f64();
            s.shiftY = r.f64();
            s.scaleX = r.f64();
            s.scaleY = r.f64();
            s.growX = r.f64();
            s.growY = r.f64();
            s.rotation = r.f64();
            s.background = r.u32();
            for (int i = 0; i < 4; i++) {
                s.corners[i] = r.f64();
            }
            s.clips = r.bool();
            s.mirrored = r.bool();
            s.material = r.str();
            s.blur = r.f64();
            if (r.bool()) {
                s.gradientKind = r.u32();
                s.gsx = r.f64();
                s.gsy = r.f64();
                s.gex = r.f64();
                s.gey = r.f64();
                int n = r.u32();
                s.stopsAt = new double[n];
                s.stopsColor = new int[n];
                for (int i = 0; i < n; i++) {
                    s.stopsAt[i] = r.f64();
                    s.stopsColor[i] = r.u32();
                }
            }
            if (r.bool()) {
                s.hasBorder = true;
                s.borderColor = r.u32();
                s.borderLeft = r.f64();
                s.borderTop = r.f64();
                s.borderRight = r.f64();
                s.borderBottom = r.f64();
                s.dash = r.f64();
                s.gap = r.f64();
                s.dashStart = r.f64();
            }
            if (r.bool()) {
                s.hasShadow = true;
                s.shadowColor = r.u32();
                s.shadowOpacity = r.f64();
                s.shadowRadius = r.f64();
                s.shadowX = r.f64();
                s.shadowY = r.f64();
            }
            return s;
        }
    }

    public static final int P_FRAME = 0, P_OPACITY = 1, P_OFFSET = 2, P_SCALE = 3, P_ROTATION = 4, P_FADE = 6,
            P_SHIFT = 7, P_GROW = 8, P_CORNERS = 9, P_BACKGROUND = 10, P_FOREGROUND = 11, P_BORDER_COLOR = 12,
            P_SHADOW = 14, P_VALUE = 17;

    public static final class Animation {
        public int property;
        public int components;
        public boolean reverses;
        public double start, duration, times;
        public double[] at;
        public double[][] values;
        public int[] curveKind;
        public double[][] curve;
    }

    public static final class Item {
        /** Where it is in {@link #items}. */
        public int index;
        public long id;
        public int parent;
        public int end;
        public int kind;
        public int flags;
        public double x, y, width, height;
        public String name;
        public Style style;
        public long stickyScroll;
        public double stickyInset, stickyLimit;
        /** A row being dragged: where it is, in the list `liftScroll`, or in its parent when that is 0. */
        public boolean lifted;
        public long liftScroll;
        public double liftX, liftY;
        public Animation[] animations;
        public Text text;
        public Image image;
        public PathData path;
        public Control control;
        public Field field;
        public Content content;
        public Scroll scroll;

        /** What is drawn later than the items beside it: 1 sticky, 2 landing, 3 lifted; 4 is drawn by its list. */
        int layer() {
            return lifted ? (liftScroll != 0 ? 4 : 3) : (flags & IS_LANDING) != 0 ? 2 : stickyScroll != 0 ? 1 : 0;
        }
    }

    public Item[] items = new Item[0];
    /** When the page needs another update if nothing happens before; infinite for never. */
    public double next = Double.POSITIVE_INFINITY;
    public double movingUntil = Double.NEGATIVE_INFINITY;
    public long focused;
    /** The page keeps the pointer `keptPointer`: no list may scroll with it until it is up. */
    public boolean keepsPointer;
    public int keptPointer;
    /** Some items are drawn out of their order. */
    boolean layered;
    /** What the last update did: items changed, and items came, went or moved in the order. */
    boolean changed, restructured;

    /** Takes an update. False when it is about an item that isn't here: only a full update helps then. */
    boolean update(ByteBuffer buffer, LongSparseArray<Item> byId) {
        LoomWire.Reader r = new LoomWire.Reader(buffer);
        restructured = r.bool();
        int count = r.u32();
        if (restructured) {
            Item[] now = new Item[count];
            for (int i = 0; i < count; i++) {
                Item it;
                if (r.bool()) {
                    it = readItem(r);
                } else {
                    it = byId.get(r.u64());
                    if (it == null) {
                        return false;
                    }
                    it.parent = r.u32();
                    it.end = r.u32();
                }
                it.index = i;
                now[i] = it;
            }
            items = now;
            byId.clear();
            for (Item it : now) {
                byId.put(it.id, it);
            }
            changed = true;
        } else {
            if (count != items.length) {
                return false;
            }
            int n = r.u32();
            for (int i = 0; i < n; i++) {
                int index = r.u32();
                Item it = readItem(r);
                if (items[index].id != it.id) {
                    return false;
                }
                it.index = index;
                items[index] = it;
                byId.put(it.id, it);
            }
            changed = n > 0;
        }
        if (changed) {
            layered = false;
            for (Item it : items) {
                layered |= it.layer() != 0;
            }
        }
        next = r.f64();
        movingUntil = r.f64();
        focused = r.u64();
        keepsPointer = r.bool();
        keptPointer = r.u32();
        return true;
    }

    private static Item readItem(LoomWire.Reader r) {
        Item it = new Item();
        it.id = r.u64();
        it.parent = r.u32();
        it.end = r.u32();
        it.kind = r.u32();
        it.flags = r.u32();
        it.x = r.f64();
        it.y = r.f64();
        it.width = r.f64();
        it.height = r.f64();
        it.name = r.str();
        it.style = Style.read(r);
        if (r.bool()) {
            it.stickyScroll = r.u64();
            it.stickyInset = r.f64();
            it.stickyLimit = r.f64();
        }
        if (r.bool()) {
            it.lifted = true;
            it.liftScroll = r.u64();
            it.liftX = r.f64();
            it.liftY = r.f64();
        }
        int animations = r.u32();
        it.animations = new Animation[animations];
        for (int a = 0; a < animations; a++) {
            Animation an = new Animation();
            an.property = r.u32();
            an.components = r.u8();
            an.reverses = r.bool();
            an.start = r.f64();
            an.duration = r.f64();
            an.times = r.f64();
            int keys = r.u32();
            an.at = new double[keys];
            an.values = new double[keys][4];
            an.curveKind = new int[keys];
            an.curve = new double[keys][4];
            for (int k = 0; k < keys; k++) {
                an.at[k] = r.f64();
                for (int c = 0; c < 4; c++) {
                    an.values[k][c] = r.f64();
                }
                an.curveKind[k] = r.u32();
                for (int c = 0; c < 4; c++) {
                    an.curve[k][c] = r.f64();
                }
            }
            it.animations[a] = an;
        }
        switch (it.kind) {
            case TEXT:
                it.text = Text.read(r);
                break;
            case IMAGE:
                it.image = Image.read(r);
                break;
            case PATH: {
                PathData p = new PathData();
                int steps = r.u32();
                p.steps = r.bytes(steps);
                int points = r.u32();
                p.points = new double[points * 2];
                for (int i = 0; i < points * 2; i++) {
                    p.points[i] = r.f64();
                }
                p.evenOdd = r.bool();
                p.fill = r.u32();
                p.line = r.u32();
                p.lineWidth = r.f64();
                p.lineEnd = r.u32();
                p.lineJoin = r.u32();
                p.lineFrom = r.f64();
                p.lineTo = r.f64();
                it.path = p;
                break;
            }
            case CONTROL:
                it.control = Control.read(r);
                break;
            case FIELD:
                it.field = Field.read(r);
                break;
            case CONTENT:
                it.content = Content.read(r);
                break;
            case SCROLL: {
                Scroll s = new Scroll();
                s.flags = r.u32();
                s.min = r.f64();
                s.max = r.f64();
                s.readyFrom = r.f64();
                s.readyTo = r.f64();
                s.look = r.str();
                it.scroll = s;
                break;
            }
            default:
                break;
        }
        return it;
    }

    /** What the page wants done, from nativeEvents. */
    public static final class Event {
        public static final int CALL = 0, NAMED = 1, SCROLL = 2, FOCUS = 3, CANCEL = 4, FAILED = 5, STATE = 6,
                CHOOSE = 7, GLIDE = 8;

        public int kind;
        public int function;
        public long call;
        public String name;
        public List<Object> arguments;
        public long item;
        public double to; // of a scroll, or the speed of a glide in points a second
        public double duration;
        public double until; // where a glide stops

        public static List<Event> readAll(ByteBuffer buffer) {
            LoomWire.Reader r = new LoomWire.Reader(buffer);
            int count = r.u32();
            ArrayList<Event> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                Event e = new Event();
                e.kind = r.u32();
                e.function = r.u32();
                e.call = r.u64();
                e.name = r.str();
                e.arguments = r.values();
                e.item = r.u64();
                e.to = r.f64();
                e.duration = r.f64();
                r.u32();
                for (int c = 0; c < 4; c++) {
                    r.f64();
                }
                e.until = r.f64();
                list.add(e);
            }
            return list;
        }

        @Override
        public String toString() {
            return "Event{" + kind + " " + name + " " + arguments + " item=" + item + "}";
        }
    }
}
