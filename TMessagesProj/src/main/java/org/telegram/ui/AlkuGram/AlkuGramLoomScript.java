package org.telegram.ui.AlkuGram;

import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AlkuGram: a Loom interpreter for plugin screens (the iOS app compiles the same documents with Telegram's Loom).
 * It covers the language plugins use: state, let, func, on, component, view trees with modifiers and trailing blocks,
 * if / for … key, string interpolation, records and lists, lambdas, await ui.confirm / ui.menu, emit and the standard
 * list and text functions. The view tree it produces is drawn by {@link AlkuGramLoomView}.
 */
public final class AlkuGramLoomScript {

    private AlkuGramLoomScript() {
    }

    public static final class LoomError extends RuntimeException {
        LoomError(String message) {
            super(message);
        }
    }

    // region Values

    /** An enum shorthand: {@code .leading}, {@code .caption}, {@code .accent}. */
    public static final class Sym {
        public final String name;

        Sym(String name) {
            this.name = name;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Sym && ((Sym) o).name.equals(name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** {@code $name}: a two-way binding to a state slot. */
    public static final class Binding {
        final Doc doc;
        public final String name;

        Binding(Doc doc, String name) {
            this.doc = doc;
            this.name = name;
        }

        public Object get() {
            synchronized (doc.lock) {
                return doc.state.get(name);
            }
        }

        public void set(Object value) {
            synchronized (doc.lock) {
                doc.setState(name, value);
            }
        }
    }

    static final class Namespace {
        final String name;

        Namespace(String name) {
            this.name = name;
        }
    }

    /** A function value: func, lambda, trailing block or event handler, with the scope it was made in. */
    public static final class Closure {
        final ArrayList<String> params;
        final ArrayList<Expr> defaults;
        final Block block;
        final Expr expr;
        final Env env;

        Closure(ArrayList<String> params, ArrayList<Expr> defaults, Block block, Expr expr, Env env) {
            this.params = params;
            this.defaults = defaults;
            this.block = block;
            this.expr = expr;
            this.env = env;
        }

        boolean hasAwait() {
            return block != null && block.hasAwait;
        }

        Object call(List<Object> args, List<String> labels) {
            final Env e = new Env(env.doc, env);
            for (int i = 0; i < params.size(); i++) {
                Object v = null;
                boolean found = false;
                if (labels != null) {
                    final int at = labels.indexOf(params.get(i));
                    if (at >= 0) {
                        v = args.get(at);
                        found = true;
                    }
                }
                if (!found) {
                    int positional = 0;
                    for (int j = 0; j < args.size(); j++) {
                        if (labels == null || labels.get(j) == null) {
                            if (positional == i) {
                                v = args.get(j);
                                found = true;
                                break;
                            }
                            positional++;
                        }
                    }
                }
                if (!found && defaults != null && defaults.get(i) != null) {
                    v = defaults.get(i).eval(e);
                }
                e.vars.put(params.get(i), v);
            }
            return run(e);
        }

        /** Runs with implicit names bound (newValue, id, from, to, x). */
        Object callImplicit(Map<String, Object> implicit) {
            final Env e = new Env(env.doc, env);
            if (implicit != null) {
                e.vars.putAll(implicit);
            }
            return run(e);
        }

        private Object run(Env e) {
            if (expr != null) {
                return expr.eval(e);
            }
            try {
                block.exec(e, null);
            } catch (ReturnSignal r) {
                return r.value;
            }
            return null;
        }
    }

    static final class Component {
        final String name;
        final ArrayList<String> params;
        final ArrayList<Expr> defaults;
        final Block body;

        Component(String name, ArrayList<String> params, ArrayList<Expr> defaults, Block body) {
            this.name = name;
            this.params = params;
            this.defaults = defaults;
            this.body = body;
        }
    }

    /** A modifier call on a view: {@code .padding(h: 16)}, {@code .onTap { … }}. */
    public static final class Mod {
        public final String name;
        public final ArrayList<Object> args;
        public final ArrayList<String> labels;
        public final Closure block;

        Mod(String name, ArrayList<Object> args, ArrayList<String> labels, Closure block) {
            this.name = name;
            this.args = args;
            this.labels = labels;
            this.block = block;
        }

        public Object arg(int index) {
            int positional = 0;
            for (int i = 0; i < args.size(); i++) {
                if (labels.get(i) == null) {
                    if (positional == index) {
                        return args.get(i);
                    }
                    positional++;
                }
            }
            return null;
        }

        public Object named(String label) {
            final int at = labels.indexOf(label);
            return at < 0 ? null : args.get(at);
        }

        public boolean has(String label) {
            return labels.contains(label);
        }

        public int positionalCount() {
            int n = 0;
            for (String l : labels) {
                if (l == null) {
                    n++;
                }
            }
            return n;
        }
    }

    /** One element of the evaluated view tree. Groups ({@code #group}) are flattened into their parent. */
    public static final class VNode {
        public final String type;
        public final ArrayList<Object> args;
        public final ArrayList<String> labels;
        public final ArrayList<Object> children = new ArrayList<>();
        public final ArrayList<Mod> mods = new ArrayList<>();
        public Closure action;
        public Object key;
        /** For {@code #lazy}: rows of a List made on demand. */
        public LazyFor lazy;

        VNode(String type, ArrayList<Object> args, ArrayList<String> labels) {
            this.type = type;
            this.args = args == null ? new ArrayList<>() : args;
            this.labels = labels == null ? new ArrayList<>() : labels;
        }

        public Object arg(int index) {
            int positional = 0;
            for (int i = 0; i < args.size(); i++) {
                if (labels.get(i) == null) {
                    if (positional == index) {
                        return args.get(i);
                    }
                    positional++;
                }
            }
            return null;
        }

        public Object named(String label) {
            final int at = labels.indexOf(label);
            return at < 0 ? null : args.get(at);
        }

        public boolean has(String label) {
            return labels.contains(label);
        }

        /** The last modifier with that name, or null. */
        public Mod mod(String name) {
            for (int i = mods.size() - 1; i >= 0; i--) {
                if (mods.get(i).name.equals(name)) {
                    return mods.get(i);
                }
            }
            return null;
        }

        /** The value of {@code .id(…)}, if any. */
        public String id() {
            final Mod m = mod("id");
            return m == null || m.arg(0) == null ? null : str(m.arg(0));
        }
    }

    public static final class LazyFor {
        public final List<Object> items;
        final String var;
        final Expr keyExpr;
        final Block body;
        final Env env;

        LazyFor(List<Object> items, String var, Expr keyExpr, Block body, Env env) {
            this.items = items;
            this.var = var;
            this.keyExpr = keyExpr;
            this.body = body;
            this.env = env;
        }
    }

    // endregion

    // region Document

    public interface Host {
        void emit(String name, List<Object> args);

        /** State changed: draw again (any thread). */
        void stateChanged();

        void confirm(String title, String text, String ok, boolean destructive, Utilities.Callback<Boolean> done);

        /** {@code done} gets the chosen item's id, or null when dismissed. */
        void menu(String title, List<Object> items, Utilities.Callback<Object> done);

        void shake(String id);

        void focus(String id);

        void scrollTo(String id, String anchor, Object offset, boolean animated);
    }

    /** A compiled document: its declarations and root. Immutable, shared by every screen opened from it. */
    public static final class Program {
        final ArrayList<Object> decls = new ArrayList<>();
        final Block root = new Block();
    }

    private static final class StateDecl {
        final String name;
        final Expr init;

        StateDecl(String name, Expr init) {
            this.name = name;
            this.init = init;
        }
    }

    private static final class LetDecl {
        final String name;
        final Expr init;

        LetDecl(String name, Expr init) {
            this.name = name;
            this.init = init;
        }
    }

    private static final class FuncDecl {
        final String name;
        final boolean handler;
        final ArrayList<String> params;
        final ArrayList<Expr> defaults;
        final Block body;

        FuncDecl(String name, boolean handler, ArrayList<String> params, ArrayList<Expr> defaults, Block body) {
            this.name = name;
            this.handler = handler;
            this.params = params;
            this.defaults = defaults;
            this.body = body;
        }
    }

    public static Program compile(String source) {
        if (source.length() > 512 * 1024) {
            throw new LoomError("Loom source is larger than 512 KB");
        }
        return new Parser(new Lexer(source).tokenize()).parseProgram();
    }

    /** A running document: its state, functions and handlers. Interpreter work happens under {@link #lock}. */
    public static final class Doc {
        public final Object lock = new Object();
        final Program program;
        final HashMap<String, Object> state = new HashMap<>();
        final HashMap<String, Closure> handlers = new HashMap<>();
        final HashMap<String, Component> components = new HashMap<>();
        final Env global;
        public Host host;
        private float pendingAnimation;
        private boolean dirty;
        int handlerDepth;

        public Doc(Program program, Map<String, Object> initial) {
            this.program = program;
            this.global = new Env(this, null);
            this.global.isGlobal = true;
            synchronized (lock) {
                for (Object d : program.decls) {
                    if (d instanceof FuncDecl) {
                        final FuncDecl f = (FuncDecl) d;
                        final Closure c = new Closure(f.params, f.defaults, f.body, null, global);
                        if (f.handler) {
                            handlers.put(f.name, c);
                        } else {
                            global.vars.put(f.name, c);
                        }
                    } else if (d instanceof Component) {
                        components.put(((Component) d).name, (Component) d);
                    }
                }
                for (Object d : program.decls) {
                    try {
                        if (d instanceof StateDecl) {
                            final StateDecl s = (StateDecl) d;
                            state.put(s.name, initial != null && initial.containsKey(s.name) ? initial.get(s.name) : s.init.eval(global));
                        } else if (d instanceof LetDecl) {
                            final LetDecl l = (LetDecl) d;
                            global.vars.put(l.name, l.init.eval(global));
                        }
                    } catch (RuntimeException e) {
                        FileLog.e("AlkuGramLoom: " + e.getMessage());
                    }
                }
                // State the plugin passes in without a declaration still reads (as on iOS).
                if (initial != null) {
                    for (Map.Entry<String, Object> e : initial.entrySet()) {
                        if (!state.containsKey(e.getKey())) {
                            state.put(e.getKey(), e.getValue());
                        }
                    }
                }
            }
        }

        /** Under lock. */
        void setState(String name, Object value) {
            state.put(name, value);
            dirty = true;
            if (host != null) {
                host.stateChanged();
            }
        }

        /** From the plugin (screen.set). */
        public void set(String name, Object value) {
            synchronized (lock) {
                setState(name, value);
            }
        }

        public float takeAnimation() {
            synchronized (lock) {
                final float a = pendingAnimation;
                pendingAnimation = 0;
                return a;
            }
        }

        /** Under lock. The root view, evaluated against the current state. */
        public VNode evaluateRoot() {
            dirty = false;
            final ArrayList<Object> out = new ArrayList<>();
            program.root.exec(global, out);
            if (out.size() == 1 && out.get(0) instanceof VNode) {
                return (VNode) out.get(0);
            }
            final VNode stack = new VNode("VStack", null, null);
            stack.children.addAll(out);
            return stack;
        }

        /** Under lock. One row of a lazy List. */
        public VNode evaluateRow(LazyFor lazy, int index) {
            final Env e = new Env(this, lazy.env);
            final Object item = lazy.items.get(index);
            e.vars.put(lazy.var, item);
            final ArrayList<Object> out = new ArrayList<>();
            lazy.body.exec(e, out);
            final VNode row;
            if (out.size() == 1 && out.get(0) instanceof VNode) {
                row = (VNode) out.get(0);
            } else {
                row = new VNode("VStack", null, null);
                row.children.addAll(out);
            }
            row.key = lazy.keyExpr != null ? lazy.keyExpr.eval(e) : (long) index;
            return row;
        }

        /**
         * Runs an action (a button, a modifier block, an event handler) and then lets the view redraw. An action that
         * awaits a dialog runs on its own thread so the main thread is free to show it.
         */
        public void run(Closure closure, Map<String, Object> implicit) {
            run(closure, implicit, null);
        }

        void run(Closure closure, Map<String, Object> implicit, List<Object> args) {
            if (closure == null) {
                return;
            }
            final Runnable r = () -> {
                synchronized (lock) {
                    try {
                        if (args != null) {
                            closure.call(args, null);
                        } else {
                            closure.callImplicit(implicit);
                        }
                    } catch (ReturnSignal ignore) {
                    } catch (RuntimeException e) {
                        FileLog.e("AlkuGramLoom action: " + e.getMessage());
                    }
                }
            };
            if (closure.hasAwait()) {
                final Thread thread = new Thread(r, "AlkuGramLoomAction");
                thread.start();
            } else {
                r.run();
            }
        }

        /** {@code on name(args)}: from ui.confirm / ui.menu. */
        public void fire(String name, List<Object> args) {
            final Closure c;
            synchronized (lock) {
                c = handlers.get(name);
            }
            if (c != null) {
                run(c, null, args);
            }
        }

        /** Under lock: waits for an answer the main thread delivers. On the main thread itself it cannot wait. */
        Object await(Utilities.Callback<Utilities.Callback<Object>> start) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                FileLog.e("AlkuGramLoom: await outside an action");
                return null;
            }
            final Object pending = new Object();
            final Object[] box = {pending};
            if (host != null) {
                host.stateChanged();
            }
            start.run(value -> {
                synchronized (lock) {
                    box[0] = value;
                    lock.notifyAll();
                }
            });
            while (box[0] == pending) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    return null;
                }
            }
            return box[0];
        }
    }

    static final class Env {
        final Doc doc;
        final Env parent;
        final HashMap<String, Object> vars = new HashMap<>();
        boolean isGlobal;

        Env(Doc doc, Env parent) {
            this.doc = doc;
            this.parent = parent;
        }

        static final Object MISSING = new Object();

        Object lookup(String name) {
            for (Env e = this; e != null; e = e.parent) {
                if (e.vars.containsKey(name)) {
                    return e.vars.get(name);
                }
                if (e.isGlobal && doc.state.containsKey(name)) {
                    return doc.state.get(name);
                }
            }
            return MISSING;
        }

        void assign(String name, Object value) {
            for (Env e = this; e != null; e = e.parent) {
                if (e.isGlobal && doc.state.containsKey(name)) {
                    doc.setState(name, value);
                    return;
                }
                if (e.vars.containsKey(name)) {
                    e.vars.put(name, value);
                    return;
                }
            }
            throw new LoomError("Unknown variable " + name);
        }
    }

    // endregion

    // region Lexer

    private static final int T_ID = 0, T_NUM = 1, T_STR = 2, T_OP = 3, T_NL = 4, T_EOF = 5;

    private static final class Tok {
        final int type;
        final String text;
        final int line;
        Object num;
        ArrayList<Object> parts;

        Tok(int type, String text, int line) {
            this.type = type;
            this.text = text;
            this.line = line;
        }

        boolean is(String s) {
            return (type == T_OP || type == T_ID) && text.equals(s);
        }
    }

    /** A {@code \(…)} part of a string, parsed later. */
    private static final class RawInterp {
        final String source;

        RawInterp(String source) {
            this.source = source;
        }
    }

    private static final String[] OPS2 = {"=>", "==", "!=", "<=", ">=", "&&", "||", "+=", "-=", "*=", "/=", "??"};
    private static final String OPS1 = "+-*/%<>=!?:.,()[]{};$";
    /** After these a line break does not end the statement. */
    private static final java.util.HashSet<String> CONTINUES = new java.util.HashSet<>(java.util.Arrays.asList(
        "+", "-", "*", "/", "%", "<", ">", "<=", ">=", "==", "!=", "&&", "||", "?", ":", "=", "+=", "-=", "*=", "/=", "=>", ",", "??"));

    private static final class Lexer {
        final String s;
        int i;
        int line = 1;
        final ArrayList<Tok> out = new ArrayList<>();
        final ArrayList<Character> brackets = new ArrayList<>();

        Lexer(String s) {
            this.s = s;
        }

        ArrayList<Tok> tokenize() {
            while (i < s.length()) {
                final char c = s.charAt(i);
                if (c == '\n') {
                    line++;
                    i++;
                    final boolean inParens = !brackets.isEmpty() && brackets.get(brackets.size() - 1) != '{';
                    if (!inParens && !out.isEmpty() && out.get(out.size() - 1).type != T_NL) {
                        out.add(new Tok(T_NL, "\n", line));
                    }
                } else if (c == ' ' || c == '\t' || c == '\r') {
                    i++;
                } else if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/') {
                    while (i < s.length() && s.charAt(i) != '\n') {
                        i++;
                    }
                } else if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
                    final int end = s.indexOf("*/", i + 2);
                    i = end < 0 ? s.length() : end + 2;
                } else if (Character.isDigit(c)) {
                    number();
                } else if (Character.isLetter(c) || c == '_') {
                    final int start = i;
                    while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) {
                        i++;
                    }
                    out.add(new Tok(T_ID, s.substring(start, i), line));
                } else if (c == '"') {
                    string();
                } else {
                    String op = null;
                    for (String o : OPS2) {
                        if (s.startsWith(o, i)) {
                            op = o;
                            break;
                        }
                    }
                    if (op == null) {
                        if (OPS1.indexOf(c) < 0) {
                            throw new LoomError("Unexpected character '" + c + "' on line " + line);
                        }
                        op = String.valueOf(c);
                    }
                    i += op.length();
                    if (op.equals("(") || op.equals("[") || op.equals("{")) {
                        brackets.add(op.charAt(0));
                    } else if ((op.equals(")") || op.equals("]") || op.equals("}")) && !brackets.isEmpty()) {
                        brackets.remove(brackets.size() - 1);
                    }
                    out.add(new Tok(T_OP, op, line));
                }
            }
            out.add(new Tok(T_EOF, "", line));
            // A line starting with ".name" continues the expression above; so does a line after an operator.
            final ArrayList<Tok> result = new ArrayList<>();
            for (int k = 0; k < out.size(); k++) {
                final Tok t = out.get(k);
                if (t.type == T_NL) {
                    final Tok next = out.get(k + 1);
                    final Tok prev = result.isEmpty() ? null : result.get(result.size() - 1);
                    if (next.is(".") || next.is("else") || prev == null || prev.type == T_OP && CONTINUES.contains(prev.text)) {
                        continue;
                    }
                }
                result.add(t);
            }
            return result;
        }

        void number() {
            final int start = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '_')) {
                i++;
            }
            boolean isDouble = false;
            if (i + 1 < s.length() && s.charAt(i) == '.' && Character.isDigit(s.charAt(i + 1))) {
                isDouble = true;
                i++;
                while (i < s.length() && Character.isDigit(s.charAt(i))) {
                    i++;
                }
            }
            if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
                int j = i + 1;
                if (j < s.length() && (s.charAt(j) == '-' || s.charAt(j) == '+')) {
                    j++;
                }
                if (j < s.length() && Character.isDigit(s.charAt(j))) {
                    isDouble = true;
                    i = j;
                    while (i < s.length() && Character.isDigit(s.charAt(i))) {
                        i++;
                    }
                }
            }
            final String text = s.substring(start, i).replace("_", "");
            final Tok t = new Tok(T_NUM, text, line);
            if (isDouble) {
                t.num = Double.parseDouble(text);
            } else {
                try {
                    t.num = Long.parseLong(text);
                } catch (NumberFormatException e) {
                    t.num = Double.parseDouble(text);
                }
            }
            out.add(t);
        }

        void string() {
            i++;
            final ArrayList<Object> parts = new ArrayList<>();
            final StringBuilder sb = new StringBuilder();
            while (true) {
                if (i >= s.length()) {
                    throw new LoomError("Unterminated string on line " + line);
                }
                final char c = s.charAt(i);
                if (c == '"') {
                    i++;
                    break;
                }
                if (c == '\n') {
                    line++;
                }
                if (c == '\\' && i + 1 < s.length()) {
                    final char n = s.charAt(i + 1);
                    if (n == '(') {
                        final int start = i + 2;
                        int j = start;
                        int depth = 1;
                        while (j < s.length() && depth > 0) {
                            final char d = s.charAt(j);
                            if (d == '"') {
                                j++;
                                while (j < s.length() && s.charAt(j) != '"') {
                                    if (s.charAt(j) == '\\') {
                                        j++;
                                    }
                                    j++;
                                }
                            } else if (d == '(') {
                                depth++;
                            } else if (d == ')') {
                                depth--;
                                if (depth == 0) {
                                    break;
                                }
                            }
                            j++;
                        }
                        if (sb.length() > 0) {
                            parts.add(sb.toString());
                            sb.setLength(0);
                        }
                        parts.add(new RawInterp(s.substring(start, Math.min(j, s.length()))));
                        i = j + 1;
                        continue;
                    }
                    i += 2;
                    switch (n) {
                        case 'n': sb.append('\n'); break;
                        case 't': sb.append('\t'); break;
                        case 'r': sb.append('\r'); break;
                        case '0': sb.append('\0'); break;
                        case 'u':
                            if (i < s.length() && s.charAt(i) == '{') {
                                final int end = s.indexOf('}', i);
                                if (end > 0) {
                                    try {
                                        sb.appendCodePoint(Integer.parseInt(s.substring(i + 1, end), 16));
                                    } catch (NumberFormatException ignore) {
                                    }
                                    i = end + 1;
                                }
                            }
                            break;
                        default: sb.append(n); break;
                    }
                    continue;
                }
                sb.append(c);
                i++;
            }
            if (sb.length() > 0 || parts.isEmpty()) {
                parts.add(sb.toString());
            }
            final Tok t = new Tok(T_STR, "\"", line);
            t.parts = parts;
            out.add(t);
        }
    }

    // endregion

    // region Parser

    private static final class Parser {
        final ArrayList<Tok> t;
        int p;
        boolean noTrailing;
        boolean sawAwait;

        Parser(ArrayList<Tok> tokens) {
            this.t = tokens;
        }

        Tok peek() {
            return t.get(p);
        }

        Tok peek(int ahead) {
            return t.get(Math.min(p + ahead, t.size() - 1));
        }

        Tok next() {
            final Tok tok = t.get(p);
            if (tok.type != T_EOF) {
                p++;
            }
            return tok;
        }

        boolean accept(String s) {
            if (peek().is(s) && peek().type != T_STR) {
                p++;
                return true;
            }
            return false;
        }

        Tok expect(String s) {
            if (!peek().is(s)) {
                throw error("Expected '" + s + "'");
            }
            return next();
        }

        String ident() {
            final Tok tok = next();
            if (tok.type != T_ID) {
                throw new LoomError("Expected a name on line " + tok.line + ", found '" + tok.text + "'");
            }
            return tok.text;
        }

        LoomError error(String message) {
            final Tok tok = peek();
            return new LoomError(message + " on line " + tok.line + (tok.type == T_EOF ? " (end of document)" : ", found '" + tok.text + "'"));
        }

        void skipSeparators() {
            while (peek().type == T_NL || peek().is(";")) {
                p++;
            }
        }

        Program parseProgram() {
            final Program program = new Program();
            while (true) {
                skipSeparators();
                final Tok tok = peek();
                if (tok.type == T_EOF) {
                    break;
                }
                if (tok.type == T_ID && tok.text.equals("import")) {
                    next();
                    ident();
                    while (accept(".")) {
                        ident();
                    }
                } else if (tok.type == T_ID && tok.text.equals("state") && peek(1).type == T_ID) {
                    next();
                    final String name = ident();
                    if (accept(":")) {
                        skipType();
                    }
                    expect("=");
                    program.decls.add(new StateDecl(name, expression()));
                } else if (tok.type == T_ID && (tok.text.equals("let") || tok.text.equals("var")) && peek(1).type == T_ID) {
                    next();
                    final String name = ident();
                    if (accept(":")) {
                        skipType();
                    }
                    expect("=");
                    program.decls.add(new LetDecl(name, expression()));
                } else if (tok.type == T_ID && (tok.text.equals("func") || tok.text.equals("on")) && peek(1).type == T_ID) {
                    next();
                    final String name = ident();
                    final ArrayList<String> params = new ArrayList<>();
                    final ArrayList<Expr> defaults = new ArrayList<>();
                    if (peek().is("(")) {
                        parameters(params, defaults);
                    }
                    if (accept("->")) {
                        skipType();
                    }
                    program.decls.add(new FuncDecl(name, tok.text.equals("on"), params, defaults, functionBody()));
                } else if (tok.type == T_ID && tok.text.equals("component") && peek(1).type == T_ID) {
                    next();
                    final String name = ident();
                    final ArrayList<String> params = new ArrayList<>();
                    final ArrayList<Expr> defaults = new ArrayList<>();
                    if (peek().is("(")) {
                        parameters(params, defaults);
                    }
                    program.decls.add(new Component(name, params, defaults, block()));
                } else {
                    program.root.stmts.add(statement());
                }
            }
            return program;
        }

        /** Types are optional annotations; they are read and ignored. */
        void skipType() {
            int depth = 0;
            while (peek().type != T_EOF) {
                final Tok tok = peek();
                if (depth == 0 && (tok.is("=") || tok.is(",") || tok.is(")") || tok.is("{") || tok.type == T_NL)) {
                    return;
                }
                if (tok.is("[") || tok.is("(")) {
                    depth++;
                } else if (tok.is("]") || tok.is(")")) {
                    depth--;
                }
                next();
            }
        }

        void parameters(ArrayList<String> params, ArrayList<Expr> defaults) {
            expect("(");
            while (!peek().is(")")) {
                params.add(ident());
                if (accept(":")) {
                    skipType();
                }
                defaults.add(accept("=") ? expression() : null);
                if (!accept(",")) {
                    break;
                }
            }
            expect(")");
        }

        Block functionBody() {
            final boolean outer = sawAwait;
            sawAwait = false;
            final Block b = block();
            b.hasAwait = sawAwait;
            sawAwait = outer || sawAwait;
            return b;
        }

        Block block() {
            final boolean savedNoTrailing = noTrailing;
            noTrailing = false;
            expect("{");
            final Block b = new Block();
            while (true) {
                skipSeparators();
                if (accept("}")) {
                    break;
                }
                if (peek().type == T_EOF) {
                    throw error("Expected '}'");
                }
                b.stmts.add(statement());
            }
            noTrailing = savedNoTrailing;
            return b;
        }

        Stmt statement() {
            final Tok tok = peek();
            if (tok.type == T_ID) {
                switch (tok.text) {
                    case "if":
                        return ifStatement();
                    case "for": {
                        next();
                        final String var = ident();
                        String var2 = null;
                        if (accept(",")) {
                            var2 = ident();
                        }
                        if (!peek().is("in")) {
                            throw error("Expected 'in'");
                        }
                        next();
                        final For f = new For();
                        f.var = var;
                        f.var2 = var2;
                        f.iterable = condition();
                        if (peek().is("key")) {
                            next();
                            f.key = condition();
                        }
                        f.body = block();
                        // Modifiers on the rows as a whole: }.onMove { … }
                        while (peek().is(".") && peek(1).type == T_ID) {
                            next();
                            final String name = ident();
                            final ArrayList<Expr> args = new ArrayList<>();
                            final ArrayList<String> labels = new ArrayList<>();
                            if (peek().is("(")) {
                                arguments(args, labels);
                            }
                            Block trailing = null;
                            if (peek().is("{")) {
                                trailing = functionBody();
                            }
                            f.mods.add(new ModExpr(name, args, labels, trailing));
                        }
                        return f;
                    }
                    case "let":
                    case "var":
                        if (peek(1).type == T_ID) {
                            next();
                            final String name = ident();
                            if (accept(":")) {
                                skipType();
                            }
                            expect("=");
                            return new Let(name, expression());
                        }
                        break;
                    case "return": {
                        next();
                        if (peek().type == T_NL || peek().is("}") || peek().is(";") || peek().type == T_EOF) {
                            return new Return(null);
                        }
                        return new Return(expression());
                    }
                    case "content":
                        if (peek(1).type == T_NL || peek(1).is("}") || peek(1).is(";") || peek(1).type == T_EOF) {
                            next();
                            return new ContentStmt();
                        }
                        break;
                    case "break":
                    case "continue":
                        next();
                        return new Jump(tok.text.equals("break"));
                }
            }
            final Expr e = expression();
            final Tok op = peek();
            if (op.type == T_OP && (op.text.equals("=") || op.text.equals("+=") || op.text.equals("-=") || op.text.equals("*=") || op.text.equals("/="))) {
                next();
                if (!(e instanceof Ident || e instanceof Member || e instanceof Index)) {
                    throw new LoomError("Cannot assign on line " + op.line);
                }
                return new Assign(e, op.text, expression());
            }
            return new ExprStmt(e);
        }

        Stmt ifStatement() {
            expect("if");
            final If s = new If();
            s.cond = condition();
            s.then = block();
            if (peek().is("else")) {
                next();
                if (peek().is("if")) {
                    final Block b = new Block();
                    b.stmts.add(ifStatement());
                    s.otherwise = b;
                } else {
                    s.otherwise = block();
                }
            }
            return s;
        }

        /** An expression before a block ({@code if x {}}): no trailing closures there. */
        Expr condition() {
            final boolean saved = noTrailing;
            noTrailing = true;
            final Expr e = expression();
            noTrailing = saved;
            return e;
        }

        Expr expression() {
            return ternary();
        }

        Expr ternary() {
            final Expr c = coalesce();
            if (accept("?")) {
                final Expr a = ternary();
                expect(":");
                final Expr b = ternary();
                return new Ternary(c, a, b);
            }
            return c;
        }

        Expr coalesce() {
            Expr l = or();
            while (accept("??")) {
                l = new Binary("??", l, or());
            }
            return l;
        }

        Expr or() {
            Expr l = and();
            while (accept("||")) {
                l = new Binary("||", l, and());
            }
            return l;
        }

        Expr and() {
            Expr l = equality();
            while (accept("&&")) {
                l = new Binary("&&", l, equality());
            }
            return l;
        }

        Expr equality() {
            Expr l = comparison();
            while (peek().is("==") || peek().is("!=")) {
                final String op = next().text;
                l = new Binary(op, l, comparison());
            }
            return l;
        }

        Expr comparison() {
            Expr l = additive();
            while (peek().type == T_OP && (peek().is("<") || peek().is(">") || peek().is("<=") || peek().is(">="))) {
                final String op = next().text;
                l = new Binary(op, l, additive());
            }
            return l;
        }

        Expr additive() {
            Expr l = multiplicative();
            while (peek().type == T_OP && (peek().is("+") || peek().is("-"))) {
                final String op = next().text;
                l = new Binary(op, l, multiplicative());
            }
            return l;
        }

        Expr multiplicative() {
            Expr l = unary();
            while (peek().type == T_OP && (peek().is("*") || peek().is("/") || peek().is("%"))) {
                final String op = next().text;
                l = new Binary(op, l, unary());
            }
            return l;
        }

        Expr unary() {
            if (peek().type == T_OP && peek().is("!")) {
                next();
                return new Unary("!", unary());
            }
            if (peek().type == T_OP && peek().is("-")) {
                next();
                return new Unary("-", unary());
            }
            if (peek().type == T_ID && peek().text.equals("await")) {
                next();
                sawAwait = true;
                return new Await(unary());
            }
            return postfix(primary());
        }

        Expr postfix(Expr e) {
            while (true) {
                final Tok tok = peek();
                if (tok.type != T_OP) {
                    return e;
                }
                if (tok.text.equals("(")) {
                    final Call c = new Call(e);
                    arguments(c.args, c.labels);
                    if (!noTrailing && peek().is("{")) {
                        c.trailing = functionBody();
                    }
                    e = c;
                } else if (tok.text.equals(".") && peek(1).type == T_ID) {
                    next();
                    e = new Member(e, ident());
                } else if (tok.text.equals("[")) {
                    next();
                    final Expr index = expression();
                    expect("]");
                    e = new Index(e, index);
                } else if (tok.text.equals("{") && !noTrailing && (e instanceof Ident || e instanceof Member)) {
                    final Call c = new Call(e);
                    c.trailing = functionBody();
                    e = c;
                } else {
                    return e;
                }
            }
        }

        void arguments(ArrayList<Expr> args, ArrayList<String> labels) {
            expect("(");
            final boolean saved = noTrailing;
            noTrailing = false;
            while (!peek().is(")")) {
                if (peek().type == T_ID && peek(1).is(":") && peek(1).type == T_OP) {
                    labels.add(next().text);
                    next();
                } else {
                    labels.add(null);
                }
                args.add(expression());
                if (!accept(",")) {
                    break;
                }
            }
            noTrailing = saved;
            expect(")");
        }

        Expr primary() {
            final Tok tok = next();
            switch (tok.type) {
                case T_NUM:
                    return new Lit(tok.num);
                case T_STR: {
                    if (tok.parts.size() == 1 && tok.parts.get(0) instanceof String) {
                        return new Lit(tok.parts.get(0));
                    }
                    final ArrayList<Object> parts = new ArrayList<>();
                    for (Object part : tok.parts) {
                        if (part instanceof RawInterp) {
                            final Parser inner = new Parser(new Lexer(((RawInterp) part).source).tokenize());
                            final Expr e = inner.expression();
                            sawAwait |= inner.sawAwait;
                            parts.add(e);
                        } else {
                            parts.add(part);
                        }
                    }
                    return new Template(parts);
                }
                case T_ID:
                    switch (tok.text) {
                        case "true": return new Lit(Boolean.TRUE);
                        case "false": return new Lit(Boolean.FALSE);
                        case "nil":
                        case "null": return new Lit(null);
                    }
                    if (peek().is("=>")) {
                        next();
                        final ArrayList<String> params = new ArrayList<>();
                        params.add(tok.text);
                        return lambdaBody(params);
                    }
                    return new Ident(tok.text);
                case T_OP:
                    switch (tok.text) {
                        case "(": {
                            // (a, b) => … or a parenthesised expression
                            int depth = 1, k = p;
                            while (k < t.size() && depth > 0) {
                                final Tok x = t.get(k);
                                if (x.is("(")) {
                                    depth++;
                                } else if (x.is(")")) {
                                    depth--;
                                }
                                k++;
                            }
                            if (k < t.size() && t.get(k).is("=>")) {
                                final ArrayList<String> params = new ArrayList<>();
                                while (!peek().is(")")) {
                                    params.add(ident());
                                    if (accept(":")) {
                                        skipType();
                                    }
                                    if (!accept(",")) {
                                        break;
                                    }
                                }
                                expect(")");
                                expect("=>");
                                return lambdaBody(params);
                            }
                            final boolean saved = noTrailing;
                            noTrailing = false;
                            final Expr e = expression();
                            noTrailing = saved;
                            expect(")");
                            return e;
                        }
                        case "[": {
                            final boolean saved = noTrailing;
                            noTrailing = false;
                            try {
                                if (accept("]")) {
                                    return new ListLit(new ArrayList<>());
                                }
                                if (peek().is(":") && peek(1).is("]")) {
                                    next();
                                    next();
                                    return new RecordLit(new ArrayList<>(), new ArrayList<>());
                                }
                                final Expr first = expression();
                                if (accept(":")) {
                                    final ArrayList<Expr> keys = new ArrayList<>();
                                    final ArrayList<Expr> values = new ArrayList<>();
                                    keys.add(first);
                                    values.add(expression());
                                    while (accept(",")) {
                                        if (peek().is("]")) {
                                            break;
                                        }
                                        keys.add(expression());
                                        expect(":");
                                        values.add(expression());
                                    }
                                    expect("]");
                                    return new RecordLit(keys, values);
                                }
                                final ArrayList<Expr> items = new ArrayList<>();
                                items.add(first);
                                while (accept(",")) {
                                    if (peek().is("]")) {
                                        break;
                                    }
                                    items.add(expression());
                                }
                                expect("]");
                                return new ListLit(items);
                            } finally {
                                noTrailing = saved;
                            }
                        }
                        case ".":
                            return new Lit(new Sym(ident()));
                        case "$":
                            return new BindRef(ident());
                    }
            }
            p--;
            throw error("Unexpected token");
        }

        Expr lambdaBody(ArrayList<String> params) {
            if (peek().is("{")) {
                return new LambdaLit(params, functionBody(), null);
            }
            return new LambdaLit(params, null, expression());
        }
    }

    // endregion

    // region AST

    abstract static class Expr {
        abstract Object eval(Env env);
    }

    abstract static class Stmt {
        /** {@code out} collects views in a view body; null in an action. */
        abstract void exec(Env env, ArrayList<Object> out);
    }

    static final class Block {
        final ArrayList<Stmt> stmts = new ArrayList<>();
        boolean hasAwait;

        void exec(Env env, ArrayList<Object> out) {
            final Env e = new Env(env.doc, env);
            for (Stmt s : stmts) {
                s.exec(e, out);
            }
        }
    }

    private static final class ReturnSignal extends RuntimeException {
        final Object value;

        ReturnSignal(Object value) {
            super(null, null, false, false);
            this.value = value;
        }
    }

    private static final class JumpSignal extends RuntimeException {
        final boolean isBreak;

        JumpSignal(boolean isBreak) {
            super(null, null, false, false);
            this.isBreak = isBreak;
        }
    }

    private static final class Lit extends Expr {
        final Object value;

        Lit(Object value) {
            this.value = value;
        }

        @Override
        Object eval(Env env) {
            return value;
        }
    }

    private static final class Template extends Expr {
        final ArrayList<Object> parts;

        Template(ArrayList<Object> parts) {
            this.parts = parts;
        }

        @Override
        Object eval(Env env) {
            final StringBuilder sb = new StringBuilder();
            for (Object part : parts) {
                sb.append(part instanceof Expr ? str(((Expr) part).eval(env)) : (String) part);
            }
            return sb.toString();
        }
    }

    private static final class Ident extends Expr {
        final String name;

        Ident(String name) {
            this.name = name;
        }

        @Override
        Object eval(Env env) {
            final Object v = env.lookup(name);
            if (v != Env.MISSING) {
                return v;
            }
            if (NAMESPACES.contains(name)) {
                return new Namespace(name);
            }
            final Component c = env.doc.components.get(name);
            if (c != null) {
                return c;
            }
            // A view name without arguments: Divider, Spacer
            if (!name.isEmpty() && Character.isUpperCase(name.charAt(0))) {
                return new VNode(name, null, null);
            }
            throw new LoomError("Unknown name " + name);
        }
    }

    private static final java.util.HashSet<String> NAMESPACES = new java.util.HashSet<>(java.util.Arrays.asList("ui", "scroll", "format", "text", "time", "motion"));

    private static final class BindRef extends Expr {
        final String name;

        BindRef(String name) {
            this.name = name;
        }

        @Override
        Object eval(Env env) {
            return new Binding(env.doc, name);
        }
    }

    private static final class ListLit extends Expr {
        final ArrayList<Expr> items;

        ListLit(ArrayList<Expr> items) {
            this.items = items;
        }

        @Override
        Object eval(Env env) {
            final ArrayList<Object> l = new ArrayList<>(items.size());
            for (Expr e : items) {
                l.add(e.eval(env));
            }
            return l;
        }
    }

    private static final class RecordLit extends Expr {
        final ArrayList<Expr> keys, values;

        RecordLit(ArrayList<Expr> keys, ArrayList<Expr> values) {
            this.keys = keys;
            this.values = values;
        }

        @Override
        Object eval(Env env) {
            final LinkedHashMap<String, Object> m = new LinkedHashMap<>();
            for (int i = 0; i < keys.size(); i++) {
                final Expr k = keys.get(i);
                m.put(k instanceof Ident ? ((Ident) k).name : str(k.eval(env)), values.get(i).eval(env));
            }
            return m;
        }
    }

    private static final class LambdaLit extends Expr {
        final ArrayList<String> params;
        final Block block;
        final Expr body;

        LambdaLit(ArrayList<String> params, Block block, Expr body) {
            this.params = params;
            this.block = block;
            this.body = body;
        }

        @Override
        Object eval(Env env) {
            return new Closure(params, null, block, body, env);
        }
    }

    private static final class Unary extends Expr {
        final String op;
        final Expr e;

        Unary(String op, Expr e) {
            this.op = op;
            this.e = e;
        }

        @Override
        Object eval(Env env) {
            final Object v = e.eval(env);
            if (op.equals("!")) {
                return !truthy(v);
            }
            if (v instanceof Long) {
                return -(Long) v;
            }
            return -toDouble(v);
        }
    }

    private static final class Binary extends Expr {
        final String op;
        final Expr l, r;

        Binary(String op, Expr l, Expr r) {
            this.op = op;
            this.l = l;
            this.r = r;
        }

        @Override
        Object eval(Env env) {
            switch (op) {
                case "&&":
                    return truthy(l.eval(env)) && truthy(r.eval(env));
                case "||":
                    return truthy(l.eval(env)) || truthy(r.eval(env));
                case "??": {
                    final Object a = l.eval(env);
                    return a != null ? a : r.eval(env);
                }
            }
            final Object a = l.eval(env), b = r.eval(env);
            switch (op) {
                case "==": return valueEquals(a, b);
                case "!=": return !valueEquals(a, b);
                case "<": return compare(a, b) < 0;
                case ">": return compare(a, b) > 0;
                case "<=": return compare(a, b) <= 0;
                case ">=": return compare(a, b) >= 0;
                default: return arithmetic(op, a, b);
            }
        }
    }

    private static final class Ternary extends Expr {
        final Expr c, a, b;

        Ternary(Expr c, Expr a, Expr b) {
            this.c = c;
            this.a = a;
            this.b = b;
        }

        @Override
        Object eval(Env env) {
            return truthy(c.eval(env)) ? a.eval(env) : b.eval(env);
        }
    }

    private static final class Member extends Expr {
        final Expr obj;
        final String name;

        Member(Expr obj, String name) {
            this.obj = obj;
            this.name = name;
        }

        @Override
        Object eval(Env env) {
            final Object o = obj.eval(env);
            if (o instanceof VNode) {
                // A modifier without parentheses: .bold
                final VNode n = (VNode) o;
                n.mods.add(new Mod(name, new ArrayList<>(), new ArrayList<>(), null));
                return n;
            }
            return member(o, name);
        }
    }

    private static final class Index extends Expr {
        final Expr obj, index;

        Index(Expr obj, Expr index) {
            this.obj = obj;
            this.index = index;
        }

        @Override
        Object eval(Env env) {
            return index(obj.eval(env), index.eval(env));
        }
    }

    private static final class Await extends Expr {
        final Expr e;

        Await(Expr e) {
            this.e = e;
        }

        @Override
        Object eval(Env env) {
            if (e instanceof Call) {
                return ((Call) e).evalCall(env, true);
            }
            return e.eval(env);
        }
    }

    private static final class Call extends Expr {
        final Expr callee;
        final ArrayList<Expr> args = new ArrayList<>();
        final ArrayList<String> labels = new ArrayList<>();
        Block trailing;

        Call(Expr callee) {
            this.callee = callee;
        }

        @Override
        Object eval(Env env) {
            return evalCall(env, false);
        }

        ArrayList<Object> values(Env env) {
            final ArrayList<Object> v = new ArrayList<>(args.size());
            for (Expr e : args) {
                v.add(e.eval(env));
            }
            return v;
        }

        Object evalCall(Env env, boolean awaiting) {
            final Closure trailingClosure = trailing == null ? null : new Closure(new ArrayList<>(), null, trailing, null, env);
            if (callee instanceof Member) {
                final Member m = (Member) callee;
                final Object o = m.obj.eval(env);
                final ArrayList<Object> a = values(env);
                if (o instanceof VNode) {
                    final VNode n = (VNode) o;
                    n.mods.add(new Mod(m.name, a, new ArrayList<>(labels), trailingClosure));
                    return n;
                }
                if (o instanceof Namespace) {
                    return namespaceCall(env.doc, ((Namespace) o).name, m.name, a, awaiting);
                }
                final Object f = member(o, m.name);
                if (f instanceof Closure) {
                    return ((Closure) f).call(a, labels);
                }
                // Method-style calls on values: list.filter(f) is filter(list, f)
                final ArrayList<Object> withSelf = new ArrayList<>(a.size() + 1);
                withSelf.add(o);
                withSelf.addAll(a);
                final Object r = builtin(env, m.name, withSelf, trailingClosure);
                if (r != NOT_FOUND) {
                    return r;
                }
                throw new LoomError("Unknown function " + m.name);
            }
            if (callee instanceof Ident) {
                final String name = ((Ident) callee).name;
                final Object bound = env.lookup(name);
                if (bound instanceof Closure) {
                    return ((Closure) bound).call(values(env), labels);
                }
                final Component component = env.doc.components.get(name);
                if (component != null) {
                    return instantiate(env, component, values(env), trailingClosure);
                }
                // A state slot may share a name with a function (state count, count(list)): calls still reach it.
                {
                    final ArrayList<Object> a = values(env);
                    if (name.equals("withAnimation")) {
                        synchronized (env.doc.lock) {
                            env.doc.pendingAnimation = a.isEmpty() ? 0.25f : (float) toDouble(a.get(0));
                        }
                        if (trailingClosure != null) {
                            trailingClosure.callImplicit(null);
                        }
                        return null;
                    }
                    if (!name.isEmpty() && Character.isUpperCase(name.charAt(0))) {
                        return view(env, name, a, trailingClosure);
                    }
                    final Object r = builtin(env, name, a, trailingClosure);
                    if (r != NOT_FOUND) {
                        return r;
                    }
                }
                throw new LoomError("Unknown function " + name);
            }
            final Object f = callee.eval(env);
            if (f instanceof Closure) {
                return ((Closure) f).call(values(env), labels);
            }
            throw new LoomError("Not a function");
        }

        private VNode view(Env env, String type, ArrayList<Object> a, Closure trailingClosure) {
            final VNode n = new VNode(type, a, new ArrayList<>(labels));
            if (trailing == null) {
                return n;
            }
            if (type.equals("Button") || type.equals("Link")) {
                n.action = trailingClosure;
            } else if (type.equals("List")) {
                // Rows of a List are made when they come on screen.
                final Env e = new Env(env.doc, env);
                for (Stmt s : trailing.stmts) {
                    if (s instanceof For && ((For) s).var2 == null) {
                        final For f = (For) s;
                        final VNode lazy = new VNode("#lazy", null, null);
                        lazy.lazy = new LazyFor(iterate(f.iterable.eval(e)), f.var, f.key, f.body, e);
                        n.children.add(lazy);
                    } else {
                        s.exec(e, n.children);
                    }
                }
            } else {
                trailing.exec(env, n.children);
            }
            return n;
        }

        private Object instantiate(Env env, Component c, ArrayList<Object> a, Closure content) {
            final Env e = new Env(env.doc, env.doc.global);
            for (int i = 0; i < c.params.size(); i++) {
                final String param = c.params.get(i);
                Object v = null;
                boolean found = false;
                final int at = labels.indexOf(param);
                if (at >= 0) {
                    v = a.get(at);
                    found = true;
                } else {
                    int positional = 0;
                    for (int j = 0; j < a.size(); j++) {
                        if (labels.get(j) == null) {
                            if (positional == i) {
                                v = a.get(j);
                                found = true;
                                break;
                            }
                            positional++;
                        }
                    }
                }
                if (!found && c.defaults.get(i) != null) {
                    v = c.defaults.get(i).eval(e);
                }
                e.vars.put(param, v);
            }
            e.vars.put("#content", content);
            final ArrayList<Object> out = new ArrayList<>();
            c.body.exec(e, out);
            if (out.size() == 1 && out.get(0) instanceof VNode) {
                return out.get(0);
            }
            final VNode group = new VNode("#group", null, null);
            group.children.addAll(out);
            return group;
        }
    }

    private static final class ModExpr {
        final String name;
        final ArrayList<Expr> args;
        final ArrayList<String> labels;
        final Block block;

        ModExpr(String name, ArrayList<Expr> args, ArrayList<String> labels, Block block) {
            this.name = name;
            this.args = args;
            this.labels = labels;
            this.block = block;
        }
    }

    private static final class ExprStmt extends Stmt {
        final Expr e;

        ExprStmt(Expr e) {
            this.e = e;
        }

        @Override
        void exec(Env env, ArrayList<Object> out) {
            final Object v = e.eval(env);
            if (out != null && v instanceof VNode) {
                out.add(v);
            }
        }
    }

    private static final class Assign extends Stmt {
        final Expr target;
        final String op;
        final Expr value;

        Assign(Expr target, String op, Expr value) {
            this.target = target;
            this.op = op;
            this.value = value;
        }

        @Override
        void exec(Env env, ArrayList<Object> out) {
            Object v = value.eval(env);
            if (!op.equals("=")) {
                v = arithmetic(op.substring(0, 1), target.eval(env), v);
            }
            store(env, target, v);
        }

        /** {@code a.b[c] = v} rebuilds the record or list on the way up, so state changes are seen. */
        private static void store(Env env, Expr target, Object v) {
            if (target instanceof Ident) {
                env.assign(((Ident) target).name, v);
            } else if (target instanceof Member) {
                final Member m = (Member) target;
                final Object o = m.obj.eval(env);
                final LinkedHashMap<String, Object> copy = o instanceof Map ? new LinkedHashMap<>(castMap(o)) : new LinkedHashMap<>();
                copy.put(m.name, v);
                store(env, m.obj, copy);
            } else if (target instanceof Index) {
                final Index ix = (Index) target;
                final Object o = ix.obj.eval(env);
                final Object key = ix.index.eval(env);
                if (o instanceof List) {
                    final ArrayList<Object> copy = new ArrayList<>(castList(o));
                    final int i = (int) toDouble(key);
                    if (i >= 0 && i < copy.size()) {
                        copy.set(i, v);
                    } else if (i == copy.size()) {
                        copy.add(v);
                    }
                    store(env, ix.obj, copy);
                } else {
                    final LinkedHashMap<String, Object> copy = o instanceof Map ? new LinkedHashMap<>(castMap(o)) : new LinkedHashMap<>();
                    copy.put(str(key), v);
                    store(env, ix.obj, copy);
                }
            }
        }
    }

    private static final class Let extends Stmt {
        final String name;
        final Expr value;

        Let(String name, Expr value) {
            this.name = name;
            this.value = value;
        }

        @Override
        void exec(Env env, ArrayList<Object> out) {
            env.vars.put(name, value.eval(env));
        }
    }

    private static final class Return extends Stmt {
        final Expr value;

        Return(Expr value) {
            this.value = value;
        }

        @Override
        void exec(Env env, ArrayList<Object> out) {
            throw new ReturnSignal(value == null ? null : value.eval(env));
        }
    }

    private static final class Jump extends Stmt {
        final boolean isBreak;

        Jump(boolean isBreak) {
            this.isBreak = isBreak;
        }

        @Override
        void exec(Env env, ArrayList<Object> out) {
            throw new JumpSignal(isBreak);
        }
    }

    private static final class ContentStmt extends Stmt {
        @Override
        void exec(Env env, ArrayList<Object> out) {
            final Object c = env.lookup("#content");
            if (c instanceof Closure && out != null) {
                final Closure closure = (Closure) c;
                closure.block.exec(closure.env, out);
            }
        }
    }

    private static final class If extends Stmt {
        Expr cond;
        Block then, otherwise;

        @Override
        void exec(Env env, ArrayList<Object> out) {
            if (truthy(cond.eval(env))) {
                then.exec(env, out);
            } else if (otherwise != null) {
                otherwise.exec(env, out);
            }
        }
    }

    private static final class For extends Stmt {
        String var, var2;
        Expr iterable, key;
        Block body;
        final ArrayList<ModExpr> mods = new ArrayList<>();

        @Override
        void exec(Env env, ArrayList<Object> out) {
            final List<Object> items = iterate(iterable.eval(env));
            final ArrayList<Object> rows = out == null ? null : new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                final Env e = new Env(env.doc, env);
                if (var2 != null) {
                    e.vars.put(var, (long) i);
                    e.vars.put(var2, items.get(i));
                } else {
                    e.vars.put(var, items.get(i));
                }
                final ArrayList<Object> produced = rows == null ? null : new ArrayList<>();
                try {
                    body.exec(e, produced);
                } catch (JumpSignal j) {
                    if (j.isBreak) {
                        break;
                    }
                }
                if (produced != null) {
                    final Object k = key != null ? key.eval(e) : (Object) (long) i;
                    for (int j = 0; j < produced.size(); j++) {
                        final Object node = produced.get(j);
                        if (node instanceof VNode && ((VNode) node).key == null) {
                            ((VNode) node).key = produced.size() == 1 ? k : str(k) + "#" + j;
                        }
                        rows.add(node);
                    }
                }
            }
            if (out == null) {
                return;
            }
            if (mods.isEmpty()) {
                out.addAll(rows);
                return;
            }
            final VNode group = new VNode("#group", null, null);
            group.children.addAll(rows);
            for (ModExpr m : mods) {
                final ArrayList<Object> a = new ArrayList<>();
                for (Expr x : m.args) {
                    a.add(x.eval(env));
                }
                group.mods.add(new Mod(m.name, a, m.labels, m.block == null ? null : new Closure(new ArrayList<>(), null, m.block, null, env)));
            }
            out.add(group);
        }
    }

    // endregion

    // region Values helpers

    static final Object NOT_FOUND = new Object();

    @SuppressWarnings("unchecked")
    static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    static List<Object> castList(Object o) {
        return (List<Object>) o;
    }

    static List<Object> iterate(Object v) {
        if (v instanceof List) {
            return castList(v);
        }
        if (v instanceof Map) {
            return new ArrayList<>(castMap(v).keySet());
        }
        if (v instanceof Number) {
            final ArrayList<Object> l = new ArrayList<>();
            for (long i = 0; i < ((Number) v).longValue(); i++) {
                l.add(i);
            }
            return l;
        }
        if (v instanceof String) {
            final ArrayList<Object> l = new ArrayList<>();
            final String s = (String) v;
            for (int i = 0; i < s.length(); ) {
                final int cp = s.codePointAt(i);
                l.add(new String(Character.toChars(cp)));
                i += Character.charCount(cp);
            }
            return l;
        }
        return Collections.emptyList();
    }

    public static boolean truthy(Object v) {
        if (v == null) {
            return false;
        }
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue() != 0;
        }
        if (v instanceof String) {
            return !((String) v).isEmpty();
        }
        if (v instanceof List) {
            return !((List<?>) v).isEmpty();
        }
        return true;
    }

    public static double toDouble(Object v) {
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof Boolean) {
            return (Boolean) v ? 1 : 0;
        }
        if (v instanceof String) {
            try {
                return Double.parseDouble(((String) v).trim());
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }

    static Object number(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 9.0e15) {
            return (long) d;
        }
        return d;
    }

    public static String str(Object v) {
        if (v == null) {
            return "nil";
        }
        if (v instanceof String) {
            return (String) v;
        }
        if (v instanceof Double) {
            final double d = (Double) v;
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                return String.valueOf(d);
            }
            if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                return Long.toString((long) d);
            }
            return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
        }
        if (v instanceof List) {
            final StringBuilder sb = new StringBuilder("[");
            final List<Object> l = castList(v);
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                final Object x = l.get(i);
                sb.append(x instanceof String ? "\"" + x + "\"" : str(x));
            }
            return sb.append("]").toString();
        }
        if (v instanceof Map) {
            final StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Map.Entry<String, Object> e : castMap(v).entrySet()) {
                if (!first) {
                    sb.append(", ");
                }
                first = false;
                sb.append('"').append(e.getKey()).append("\": ").append(e.getValue() instanceof String ? "\"" + e.getValue() + "\"" : str(e.getValue()));
            }
            return sb.append(first ? ":]" : "]").toString();
        }
        return String.valueOf(v);
    }

    static boolean valueEquals(Object a, Object b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        if (a instanceof Number && b instanceof Number) {
            return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        }
        if (a instanceof List && b instanceof List) {
            final List<Object> x = castList(a), y = castList(b);
            if (x.size() != y.size()) {
                return false;
            }
            for (int i = 0; i < x.size(); i++) {
                if (!valueEquals(x.get(i), y.get(i))) {
                    return false;
                }
            }
            return true;
        }
        if (a instanceof Map && b instanceof Map) {
            final Map<String, Object> x = castMap(a), y = castMap(b);
            if (x.size() != y.size()) {
                return false;
            }
            for (Map.Entry<String, Object> e : x.entrySet()) {
                if (!y.containsKey(e.getKey()) || !valueEquals(e.getValue(), y.get(e.getKey()))) {
                    return false;
                }
            }
            return true;
        }
        if (a instanceof Sym && b instanceof String || a instanceof String && b instanceof Sym) {
            return a.toString().equals(b.toString());
        }
        return a.equals(b);
    }

    static int compare(Object a, Object b) {
        if (a instanceof String && b instanceof String) {
            return ((String) a).compareTo((String) b);
        }
        return Double.compare(toDouble(a), toDouble(b));
    }

    static Object arithmetic(String op, Object a, Object b) {
        if (op.equals("+")) {
            if (a instanceof String || b instanceof String) {
                return str(a) + str(b);
            }
            if (a instanceof List && b instanceof List) {
                final ArrayList<Object> l = new ArrayList<>(castList(a));
                l.addAll(castList(b));
                return l;
            }
            if (a instanceof Map && b instanceof Map) {
                final LinkedHashMap<String, Object> m = new LinkedHashMap<>(castMap(a));
                m.putAll(castMap(b));
                return m;
            }
        }
        if (a instanceof Long && b instanceof Long) {
            final long x = (Long) a, y = (Long) b;
            switch (op) {
                case "+": return x + y;
                case "-": return x - y;
                case "*": return x * y;
                case "/": return y == 0 ? 0L : x / y;
                case "%": return y == 0 ? 0L : x % y;
            }
        }
        final double x = toDouble(a), y = toDouble(b);
        switch (op) {
            case "+": return x + y;
            case "-": return x - y;
            case "*": return x * y;
            case "/": return y == 0 ? 0.0 : x / y;
            case "%": return y == 0 ? 0.0 : x % y;
        }
        throw new LoomError("Unknown operator " + op);
    }

    static Object member(Object o, String name) {
        if (o instanceof Map) {
            return castMap(o).get(name);
        }
        if (o instanceof List) {
            final List<Object> l = castList(o);
            switch (name) {
                case "count": return (long) l.size();
                case "isEmpty": return l.isEmpty();
                case "first": return l.isEmpty() ? null : l.get(0);
                case "last": return l.isEmpty() ? null : l.get(l.size() - 1);
            }
        }
        if (o instanceof String) {
            final String s = (String) o;
            switch (name) {
                case "count": return (long) s.codePointCount(0, s.length());
                case "isEmpty": return s.isEmpty();
            }
        }
        return null;
    }

    static Object index(Object o, Object key) {
        if (o instanceof List) {
            final List<Object> l = castList(o);
            final int i = (int) toDouble(key);
            return i >= 0 && i < l.size() ? l.get(i) : null;
        }
        if (o instanceof Map) {
            return castMap(o).get(str(key));
        }
        if (o instanceof String) {
            final List<Object> chars = iterate(o);
            final int i = (int) toDouble(key);
            return i >= 0 && i < chars.size() ? chars.get(i) : null;
        }
        return null;
    }

    private static Object callValue(Object f, Object... args) {
        if (f instanceof Closure) {
            final ArrayList<Object> a = new ArrayList<>(args.length);
            Collections.addAll(a, args);
            return ((Closure) f).call(a, null);
        }
        return null;
    }

    private static Object arg(List<Object> a, int i) {
        return i < a.size() ? a.get(i) : null;
    }

    // endregion

    // region Standard library

    private static Object builtin(Env env, String name, ArrayList<Object> a, Closure trailing) {
        final Object x = arg(a, 0);
        switch (name) {
            case "emit":
            case "send": {
                if (x == null) {
                    return null;
                }
                // As in Loom: the document's own `on name(…)` handles the event if it has one; otherwise it goes to the host.
                final ArrayList<Object> args = new ArrayList<>(a.subList(1, a.size()));
                final Closure handler = env.doc.handlers.get(str(x));
                if (handler != null && env.doc.handlerDepth < 8) {
                    env.doc.handlerDepth++;
                    try {
                        if (handler.hasAwait() && Looper.myLooper() == Looper.getMainLooper()) {
                            env.doc.run(handler, null, args);
                        } else {
                            handler.call(args, null);
                        }
                    } catch (ReturnSignal ignore) {
                    } finally {
                        env.doc.handlerDepth--;
                    }
                } else if (env.doc.host != null) {
                    env.doc.host.emit(str(x), args);
                }
                return null;
            }
            case "print":
            case "log":
                FileLog.d("AlkuGramLoom: " + str(x));
                return null;
            case "count":
            case "len":
            case "length":
                if (x instanceof List) {
                    return (long) castList(x).size();
                }
                if (x instanceof Map) {
                    return (long) castMap(x).size();
                }
                if (x instanceof String) {
                    return (long) ((String) x).codePointCount(0, ((String) x).length());
                }
                return 0L;
            case "isEmpty":
                return !truthy(x) || x instanceof Map && castMap(x).isEmpty();
            case "slice":
            case "substring":
            case "substr": {
                final List<Object> items = x instanceof String ? iterate(x) : x instanceof List ? castList(x) : Collections.emptyList();
                int from = a.size() > 1 ? (int) toDouble(a.get(1)) : 0;
                int to = a.size() > 2 && a.get(2) != null ? (int) toDouble(a.get(2)) : items.size();
                if (from < 0) {
                    from = Math.max(0, items.size() + from);
                }
                if (to < 0) {
                    to = Math.max(0, items.size() + to);
                }
                from = Math.min(from, items.size());
                to = Math.max(from, Math.min(to, items.size()));
                if (x instanceof String) {
                    final StringBuilder sb = new StringBuilder();
                    for (Object c : items.subList(from, to)) {
                        sb.append(c);
                    }
                    return sb.toString();
                }
                return new ArrayList<>(items.subList(from, to));
            }
            case "filter":
            case "where": {
                final ArrayList<Object> r = new ArrayList<>();
                for (Object item : iterate(x)) {
                    if (truthy(callValue(arg(a, 1), item))) {
                        r.add(item);
                    }
                }
                return r;
            }
            case "map": {
                final ArrayList<Object> r = new ArrayList<>();
                for (Object item : iterate(x)) {
                    r.add(callValue(arg(a, 1), item));
                }
                return r;
            }
            case "reduce": {
                Object acc = arg(a, 1);
                for (Object item : iterate(x)) {
                    acc = callValue(arg(a, 2), acc, item);
                }
                return acc;
            }
            case "any":
                for (Object item : iterate(x)) {
                    if (truthy(callValue(arg(a, 1), item))) {
                        return true;
                    }
                }
                return false;
            case "all":
                for (Object item : iterate(x)) {
                    if (!truthy(callValue(arg(a, 1), item))) {
                        return false;
                    }
                }
                return true;
            case "first":
            case "find": {
                final List<Object> items = iterate(x);
                if (a.size() > 1) {
                    for (Object item : items) {
                        if (truthy(callValue(a.get(1), item))) {
                            return item;
                        }
                    }
                    return null;
                }
                return items.isEmpty() ? null : items.get(0);
            }
            case "last": {
                final List<Object> items = iterate(x);
                return items.isEmpty() ? null : items.get(items.size() - 1);
            }
            case "findIndex": {
                final List<Object> items = iterate(x);
                for (int i = 0; i < items.size(); i++) {
                    if (truthy(callValue(arg(a, 1), items.get(i)))) {
                        return (long) i;
                    }
                }
                return -1L;
            }
            case "indexOf": {
                final List<Object> items = iterate(x);
                for (int i = 0; i < items.size(); i++) {
                    if (valueEquals(items.get(i), arg(a, 1))) {
                        return (long) i;
                    }
                }
                return -1L;
            }
            case "contains": {
                final Object y = arg(a, 1);
                if (x instanceof String) {
                    return ((String) x).contains(str(y));
                }
                if (x instanceof Map) {
                    return castMap(x).containsKey(str(y));
                }
                for (Object item : iterate(x)) {
                    if (valueEquals(item, y)) {
                        return true;
                    }
                }
                return false;
            }
            case "keys":
                return x instanceof Map ? new ArrayList<Object>(castMap(x).keySet()) : new ArrayList<>();
            case "values":
                return x instanceof Map ? new ArrayList<>(castMap(x).values()) : new ArrayList<>();
            case "join": {
                final StringBuilder sb = new StringBuilder();
                final String sep = a.size() > 1 ? str(a.get(1)) : "";
                boolean first = true;
                for (Object item : iterate(x)) {
                    if (!first) {
                        sb.append(sep);
                    }
                    first = false;
                    sb.append(str(item));
                }
                return sb.toString();
            }
            case "split": {
                final ArrayList<Object> r = new ArrayList<>();
                final String sep = str(arg(a, 1));
                if (sep.isEmpty()) {
                    return iterate(str(x));
                }
                Collections.addAll(r, (Object[]) str(x).split(java.util.regex.Pattern.quote(sep), -1));
                return r;
            }
            case "replace":
                return str(x).replace(str(arg(a, 1)), str(arg(a, 2)));
            case "upper":
                return str(x).toUpperCase(Locale.getDefault());
            case "lower":
                return str(x).toLowerCase(Locale.getDefault());
            case "trim":
                return str(x).trim();
            case "str":
            case "string":
                return x == null ? "" : str(x);
            case "int":
                return (long) toDouble(x);
            case "double":
            case "float":
                return toDouble(x);
            case "padStart":
            case "padEnd": {
                final String s = str(x);
                final int n = (int) toDouble(arg(a, 1));
                final String pad = a.size() > 2 ? str(a.get(2)) : " ";
                final StringBuilder sb = new StringBuilder();
                while (pad.length() > 0 && sb.length() + s.length() < n) {
                    sb.append(pad);
                }
                if (sb.length() + s.length() > n && n >= s.length()) {
                    sb.setLength(n - s.length());
                }
                return name.equals("padStart") ? sb + s : s + sb;
            }
            case "round": {
                if (a.size() > 1) {
                    final double f = Math.pow(10, toDouble(a.get(1)));
                    return Math.round(toDouble(x) * f) / f;
                }
                return Math.round(toDouble(x));
            }
            case "floor":
                return (long) Math.floor(toDouble(x));
            case "ceil":
                return (long) Math.ceil(toDouble(x));
            case "abs":
                return x instanceof Long ? Math.abs((Long) x) : Math.abs(toDouble(x));
            case "sqrt":
                return Math.sqrt(toDouble(x));
            case "pow":
                return number(Math.pow(toDouble(x), toDouble(arg(a, 1))));
            case "sin":
                return Math.sin(toDouble(x));
            case "cos":
                return Math.cos(toDouble(x));
            case "tan":
                return Math.tan(toDouble(x));
            case "atan2":
                return Math.atan2(toDouble(x), toDouble(arg(a, 1)));
            case "random":
                if (a.size() >= 2) {
                    final long lo = (long) toDouble(a.get(0)), hi = (long) toDouble(a.get(1));
                    return lo + (long) Math.floor(Math.random() * (hi - lo + 1));
                }
                return Math.random();
            case "min":
            case "max": {
                final List<Object> items = a.size() == 1 ? iterate(x) : a;
                Object best = null;
                for (Object item : items) {
                    if (best == null || (name.equals("min") ? compare(item, best) < 0 : compare(item, best) > 0)) {
                        best = item;
                    }
                }
                return best;
            }
            case "minBy":
            case "maxBy": {
                Object best = null, bestKey = null;
                for (Object item : iterate(x)) {
                    final Object k = callValue(arg(a, 1), item);
                    if (best == null || (name.equals("minBy") ? compare(k, bestKey) < 0 : compare(k, bestKey) > 0)) {
                        best = item;
                        bestKey = k;
                    }
                }
                return best;
            }
            case "sum": {
                Object acc = 0L;
                for (Object item : iterate(x)) {
                    acc = arithmetic("+", acc, a.size() > 1 ? callValue(a.get(1), item) : item);
                }
                return acc;
            }
            case "range": {
                long from = 0, to;
                if (a.size() >= 2) {
                    from = (long) toDouble(a.get(0));
                    to = (long) toDouble(a.get(1));
                } else {
                    to = (long) toDouble(x);
                }
                final ArrayList<Object> r = new ArrayList<>();
                for (long i = from; i < to && r.size() < 100_000; i++) {
                    r.add(i);
                }
                return r;
            }
            case "reverse":
            case "reversed": {
                final ArrayList<Object> r = new ArrayList<>(iterate(x));
                Collections.reverse(r);
                return x instanceof String ? join(r) : r;
            }
            case "sort":
            case "sorted": {
                final ArrayList<Object> r = new ArrayList<>(iterate(x));
                Collections.sort(r, AlkuGramLoomScript::compare);
                return r;
            }
            case "sortBy": {
                final ArrayList<Object> r = new ArrayList<>(iterate(x));
                final Object f = arg(a, 1);
                Collections.sort(r, (p, q) -> compare(callValue(f, p), callValue(f, q)));
                return r;
            }
            case "groupBy": {
                final LinkedHashMap<String, Object> r = new LinkedHashMap<>();
                for (Object item : iterate(x)) {
                    final String k = str(callValue(arg(a, 1), item));
                    Object l = r.get(k);
                    if (l == null) {
                        l = new ArrayList<>();
                        r.put(k, l);
                    }
                    castList(l).add(item);
                }
                return r;
            }
            case "compact": {
                final ArrayList<Object> r = new ArrayList<>();
                for (Object item : iterate(x)) {
                    if (item != null) {
                        r.add(item);
                    }
                }
                return r;
            }
            case "append": {
                final ArrayList<Object> r = new ArrayList<>(iterate(x));
                r.addAll(a.subList(1, a.size()));
                return r;
            }
            case "remove": {
                final ArrayList<Object> r = new ArrayList<>(iterate(x));
                final int i = (int) toDouble(arg(a, 1));
                if (i >= 0 && i < r.size()) {
                    r.remove(i);
                }
                return r;
            }
            case "fixed": {
                final int digits = a.size() > 1 ? (int) toDouble(a.get(1)) : 0;
                return String.format(Locale.US, "%." + Math.max(0, digits) + "f", toDouble(x));
            }
            case "hex": {
                final long v = (long) toDouble(x);
                return Long.toHexString(v);
            }
            case "plural": {
                final long n = (long) toDouble(x);
                final long n10 = Math.abs(n) % 10, n100 = Math.abs(n) % 100;
                final List<Object> forms = a.size() > 1 && a.get(1) instanceof List ? castList(a.get(1)) : a.subList(1, a.size());
                if (forms.isEmpty()) {
                    return "";
                }
                int form = n10 == 1 && n100 != 11 ? 0 : n10 >= 2 && n10 <= 4 && (n100 < 10 || n100 >= 20) ? 1 : 2;
                if (forms.size() == 2) {
                    form = n == 1 ? 0 : 1;
                }
                return str(forms.get(Math.min(form, forms.size() - 1)));
            }
        }
        return NOT_FOUND;
    }

    private static String join(List<Object> l) {
        final StringBuilder sb = new StringBuilder();
        for (Object o : l) {
            sb.append(str(o));
        }
        return sb.toString();
    }

    private static Object namespaceCall(Doc doc, String ns, String name, ArrayList<Object> a, boolean awaiting) {
        final Host host = doc.host;
        switch (ns + "." + name) {
            case "ui.confirm": {
                if (awaiting) {
                    if (host == null) {
                        return false;
                    }
                    final String title = str(arg(a, 0)), text = a.size() > 1 ? str(a.get(1)) : "", ok = a.size() > 2 ? str(a.get(2)) : "";
                    final boolean destructive = truthy(arg(a, 3));
                    return truthy(doc.await(done -> host.confirm(title, text, ok, destructive, done::run)));
                }
                if (host != null) {
                    final String event = str(arg(a, 0));
                    host.confirm(a.size() > 1 ? str(a.get(1)) : "", a.size() > 2 ? str(a.get(2)) : "", a.size() > 3 ? str(a.get(3)) : "", truthy(arg(a, 4)), ok -> {
                        if (ok != null && ok) {
                            doc.fire(event, new ArrayList<>());
                        }
                    });
                }
                return null;
            }
            case "ui.menu": {
                if (awaiting) {
                    if (host == null) {
                        return null;
                    }
                    final List<Object> items = iterate(arg(a, 0));
                    final String title = a.size() > 1 ? str(a.get(1)) : "";
                    return doc.await(done -> host.menu(title, items, done));
                }
                if (host != null) {
                    final String event = str(arg(a, 0));
                    host.menu(a.size() > 2 ? str(a.get(2)) : "", iterate(arg(a, 1)), id -> {
                        if (id != null) {
                            final ArrayList<Object> args = new ArrayList<>();
                            args.add(id);
                            doc.fire(event, args);
                        }
                    });
                }
                return null;
            }
            case "ui.shake":
                if (host != null) {
                    host.shake(str(arg(a, 0)));
                }
                return null;
            case "ui.focus":
                if (host != null) {
                    host.focus(str(arg(a, 0)));
                }
                return null;
            case "ui.pass":
                return null;
            case "scroll.to":
                if (host != null) {
                    host.scrollTo(str(arg(a, 0)), a.size() > 1 ? str(a.get(1)) : "top", null, a.size() <= 2 || truthy(a.get(2)));
                }
                return null;
            case "scroll.toOffset":
                if (host != null) {
                    host.scrollTo(str(arg(a, 0)), null, arg(a, 1), a.size() <= 2 || truthy(a.get(2)));
                }
                return null;
            case "text.digits": {
                final StringBuilder sb = new StringBuilder();
                for (char c : str(arg(a, 0)).toCharArray()) {
                    if (c >= '0' && c <= '9') {
                        sb.append(c);
                    }
                }
                return sb.toString();
            }
            case "text.number": {
                final String digits = (String) namespaceCall(doc, "text", "digits", a, false);
                try {
                    return digits.isEmpty() ? null : Long.parseLong(digits);
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            case "text.withoutEmoji": {
                final StringBuilder sb = new StringBuilder();
                final String s = str(arg(a, 0));
                for (int i = 0; i < s.length(); ) {
                    final int cp = s.codePointAt(i);
                    if (!(cp >= 0x1F000 || cp >= 0x2600 && cp <= 0x27BF || cp == 0xFE0F || cp == 0x200D)) {
                        sb.appendCodePoint(cp);
                    }
                    i += Character.charCount(cp);
                }
                return sb.toString();
            }
            case "format.bytes": {
                double v = toDouble(arg(a, 0));
                final String[] units = {"B", "KB", "MB", "GB", "TB"};
                int u = 0;
                while (v >= 1024 && u < units.length - 1) {
                    v /= 1024;
                    u++;
                }
                return u == 0 ? (long) v + " B" : String.format(Locale.US, "%.1f %s", v, units[u]);
            }
            case "format.duration": {
                final long s = (long) toDouble(arg(a, 0));
                return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
            }
            case "format.number":
                return java.text.NumberFormat.getIntegerInstance().format((long) toDouble(arg(a, 0)));
            case "format.percent": {
                final int digits = a.size() > 1 ? (int) toDouble(a.get(1)) : 0;
                return String.format(Locale.getDefault(), "%." + digits + "f%%", toDouble(arg(a, 0)) * 100);
            }
            case "format.time":
                return android.text.format.DateFormat.getTimeFormat(org.telegram.messenger.ApplicationLoader.applicationContext).format(new java.util.Date((long) (toDouble(arg(a, 0)) * 1000)));
            case "format.dateTime":
                return android.text.format.DateUtils.getRelativeTimeSpanString((long) (toDouble(arg(a, 0)) * 1000)).toString();
            case "time.now":
                return System.currentTimeMillis() / 1000.0;
            case "motion.reduced":
                return false;
        }
        throw new LoomError("Unknown function " + ns + "." + name);
    }

    // endregion

    // region JSON

    /** org.json values (or JSON text pieces) to Loom values; whole numbers become ints, as on iOS. */
    public static Object fromJson(Object json) {
        if (json == null || json == JSONObject.NULL) {
            return null;
        }
        if (json instanceof Boolean || json instanceof String) {
            return json;
        }
        if (json instanceof Number) {
            return number(((Number) json).doubleValue());
        }
        if (json instanceof JSONArray) {
            final JSONArray arr = (JSONArray) json;
            final ArrayList<Object> l = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                l.add(fromJson(arr.opt(i)));
            }
            return l;
        }
        if (json instanceof JSONObject) {
            final JSONObject o = (JSONObject) json;
            final LinkedHashMap<String, Object> m = new LinkedHashMap<>();
            final Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                final String k = keys.next();
                m.put(k, fromJson(o.opt(k)));
            }
            return m;
        }
        return String.valueOf(json);
    }

    public static Object toJson(Object v) {
        if (v == null) {
            return JSONObject.NULL;
        }
        if (v instanceof Boolean || v instanceof String || v instanceof Long) {
            return v;
        }
        if (v instanceof Double) {
            final double d = (Double) v;
            return Double.isNaN(d) || Double.isInfinite(d) ? JSONObject.NULL : v;
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof List) {
            final JSONArray arr = new JSONArray();
            for (Object x : castList(v)) {
                arr.put(toJson(x));
            }
            return arr;
        }
        if (v instanceof Map) {
            final JSONObject o = new JSONObject();
            for (Map.Entry<String, Object> e : castMap(v).entrySet()) {
                try {
                    o.put(e.getKey(), toJson(e.getValue()));
                } catch (Exception ignore) {
                }
            }
            return o;
        }
        return str(v);
    }

    // endregion
}
