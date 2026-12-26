package io.github.ashleythew.stitch.core;

import io.github.ashleythew.stitch.core.Glsl.Kind;
import io.github.ashleythew.stitch.core.Glsl.Token;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Weaves stitches into a program's vertex and fragment shaders:
 * <ol>
 * <li>the vertex inputs are read once, at the start of main, into globals the stitches have changed, and
 * every other read of them reads those globals;</li>
 * <li>each albedo sample in the fragment shader passes through the stitches' texel functions;</li>
 * <li>a hidden vertex is moved outside the clip volume.</li>
 * </ol>
 * The stitches' own names are prefixed per stitch so they can't collide.
 */
public final class Weaver {

    /** The result: the two shaders, and the stitches left out with why. */
    public record Woven(String vertex, String fragment, List<String> applied, Map<String, String> skipped) {
    }

    /** A line every vertex shader Stitch weaves carries, so a reader can tell a shader was woven already. */
    public static final String WOVEN_MARK = "// Stitch: the vertex as the stitches leave it";

    private static final String[][] FIELDS = {
        {"position", "vec3", "vec3(0.0)"}, {"uv", "vec2", "vec2(0.0)"}, {"color", "vec4", "vec4(1.0)"},
        {"normal", "vec3", "vec3(0.0, 1.0, 0.0)"}, {"light", "ivec2", "ivec2(240)"}, {"overlay", "ivec2", "ivec2(0, 10)"},
    };

    private Weaver() {
    }

    /**
     * The stitches for this target that the shape can take, in order, woven into vertex and fragment.
     * Either may be null, for a renderer that compiles one stage before reading the other (OptiFine): the
     * same stitches and shape weave the two halves the same way, so they still fit together.
     */
    public static Woven weave(String vertex, String fragment, ProgramShape shape, List<Stitch> stitches) {
        List<String> applied = new ArrayList<>();
        Map<String, String> skipped = new java.util.LinkedHashMap<>();
        List<Stitch> use = new ArrayList<>();
        for (Stitch s : stitches) {
            List<String> missing = new ArrayList<>();
            for (String r : s.requires()) {
                if (!shape.capabilities.contains(r)) {
                    missing.add(r);
                }
            }
            if (!missing.isEmpty()) {
                skipped.put(s.id(), "this program can't give " + String.join(", ", missing));
            } else if (s.passes().contains(shape.shadow ? "shadow" : "main")) {
                use.add(s);
            }
        }
        use.sort(Comparator.comparingInt(Stitch::order));
        if (use.isEmpty()) {
            return new Woven(vertex, fragment, applied, skipped);
        }
        List<Token> vt = Glsl.tokens(vertex == null ? "" : vertex);
        List<Token> ft = Glsl.tokens(fragment == null ? "" : fragment);
        int location = Math.max(Glsl.highestLocation(vt), Glsl.highestLocation(ft)) + 1;

        Set<String> wanted = new java.util.TreeSet<>();
        use.forEach(s -> {
            wanted.addAll(s.requires());
            wanted.addAll(s.uses());
        });
        boolean quad = wanted.contains("quad_corners") && shape.quadPosition != null;
        boolean screen = wanted.contains("screen_position") && shape.screen != null;
        boolean view = wanted.contains("view_rotation") && shape.viewRotation != null;
        boolean eye = wanted.contains("eye_position") && shape.eye != null;
        boolean finalColor = wanted.contains("final_color") && shape.finalWrite != null;
        // what is put on the screen in a colour of its own goes over the finished picture, where the reader draws one
        boolean overlay = screen && finalColor && shape.overlay != null;
        StringBuilder finals = new StringBuilder();
        boolean depth = wanted.contains("fragment_depth") && shape.depth != null;
        // a depth is found from the fragment's own point, so it brings the fragment's position along
        boolean fragmentPosition = (wanted.contains("fragment_position") || depth) && shape.capabilities.contains("fragment_position");
        // extensions first: nothing but directives may come before them
        StringBuilder vertexTop = new StringBuilder(shape.vertexExtensions.isBlank() ? "" : "\n" + shape.vertexExtensions.strip() + "\n");
        vertexTop.append(quad ? "\n" + shape.quadExtensions.strip() + "\n" : "");
        vertexTop.append("\n").append(WOVEN_MARK).append("\n");
        vertexTop.append(STRUCTS);
        if (wanted.contains("tangent") && shape.tangentDeclaration != null) {
            vertexTop.append(shape.tangentDeclaration.strip()).append('\n');
        }
        for (String[] f : FIELDS) {
            vertexTop.append(f[1]).append(" stitch_").append(f[0]).append(";\n");
        }
        vertexTop.append("bool stitch_hidden;\n");
        if (screen) {
            vertexTop.append("bool stitch_on_screen;\nvec4 stitch_screen_position;\n");
        }

        StringBuilder varyingsOut = new StringBuilder();
        StringBuilder varyingsIn = new StringBuilder();
        if (fragmentPosition) {
            String layout = shape.layouts ? "layout(location = " + location++ + ") " : "";
            varyingsOut.append(layout).append("out vec3 ").append(FRAGMENT_POSITION).append(";\n");
            varyingsIn.append(layout).append("in vec3 ").append(FRAGMENT_POSITION).append(";\n");
        }
        if (overlay) {
            String layout = shape.layouts ? "layout(location = " + location++ + ") " : "";
            varyingsOut.append(layout).append("flat out float ").append(OVERLAY_LAYER).append(";\n");
            varyingsIn.append(layout).append("flat in float ").append(OVERLAY_LAYER).append(";\n");
        }
        StringBuilder vertexCode = new StringBuilder(shape.preamble);
        if (shape.capabilities.contains("texture_size") && !Glsl.declaresUniform(vt, shape.sampler)) {
            vertexCode.append("uniform sampler2D ").append(shape.sampler).append(";\n");
        }
        Set<String> uniforms = new java.util.TreeSet<>();
        use.forEach(s -> uniforms.addAll(s.uniforms()));
        // what the uniforms read is declared at the top (a renderer may only take its includes there)
        vertexTop.append(declarations(shape, uniforms, vt, vertex));
        vertexCode.append(macros(shape, uniforms));
        vertexCode.append(helpers(shape, true, quad, wanted.contains("tangent")));
        if (screen) {
            vertexCode.append("vec4 stitch_screen_clip(vec2 p, float layer) {\n    ").append(shape.screen.strip()).append("\n}\n")
                .append("void stitch_set_screen_position(vec2 p, float layer) {\n")
                .append("    stitch_screen_position = stitch_screen_clip(p, layer);\n    stitch_on_screen = true;\n")
                .append(overlay ? "    " + OVERLAY_LAYER + " = layer;\n" : "").append("}\n");
        }
        if (view) {
            vertexCode.append("mat3 stitch_view_rotation() { return ").append(shape.viewRotation).append("; }\n");
        }
        if (eye) {
            vertexCode.append("vec3 stitch_eye_position() {\n    ").append(shape.eye.strip()).append("\n}\n");
        }
        // the overlay's extensions go before anything else
        String fragmentTop = (overlay ? shape.overlay.strip() + "\n" : "") + declarations(shape, uniforms, ft, fragment);
        // what the depth and the eye read, each line once, where the fragment shader hasn't it already
        java.util.Set<String> needed = new java.util.LinkedHashSet<>();
        if (depth && shape.depthDeclaration != null) {
            needed.addAll(java.util.Arrays.asList(shape.depthDeclaration.strip().split("\n")));
        }
        if (eye && shape.eyeDeclaration != null) {
            needed.addAll(java.util.Arrays.asList(shape.eyeDeclaration.strip().split("\n")));
        }
        for (String line : needed) {
            String[] words = line.replace(";", "").trim().split("\\s+");
            if (!Glsl.declaresUniform(ft, words[words.length - 1]) && (fragment == null || !fragment.contains(line.strip()))) {
                fragmentTop += line.strip() + "\n";
            }
        }
        StringBuilder fragmentCode = new StringBuilder(STRUCTS);
        if (depth) {
            // where a stitch says the surface really is; its depth is written at the end of main
            fragmentCode.append("vec3 stitch_depth_position = vec3(0.0);\nbool stitch_depth_set = false;\n")
                .append("void stitch_set_depth(vec3 position) {\n    stitch_depth_position = position;\n    stitch_depth_set = true;\n}\n")
                .append("float stitch_depth_of(vec3 p) {\n    ").append(shape.depth.strip()).append("\n}\n");
        }
        if (shape.capabilities.contains("texture_size") && !Glsl.declaresUniform(ft, shape.sampler)) {
            fragmentCode.append("uniform sampler2D ").append(shape.sampler).append(";\n");
        }
        fragmentCode.append(macros(shape, uniforms));
        fragmentCode.append(helpers(shape, false, false, false));
        if (eye) {
            fragmentCode.append("vec3 stitch_eye_position() {\n    ").append(shape.eye.strip()).append("\n}\n");
        }
        StringBuilder run = new StringBuilder("void stitch_run() {\n    StitchVertex v = StitchVertex(");
        for (int i = 0; i < FIELDS.length; i++) {
            String name = shape.inputs.get(FIELDS[i][0]);
            run.append(i > 0 ? ", " : "").append(name != null ? FIELDS[i][1] + "(" + name + ")" : FIELDS[i][2]);
        }
        run.append(", ").append(shape.corner != null ? "stitch_corner_index()" : "0").append(", false);\n");
        if (screen) {
            run.append("    stitch_on_screen = false;\n");
            if (overlay) {
                run.append("    ").append(OVERLAY_LAYER).append(" = -1.0;\n");
            }
        }
        StringBuilder texel = new StringBuilder("vec4 stitch_texel_all(vec4 texel, vec2 uv) {\n    StitchFragment f = StitchFragment(uv, ")
            .append(shape.shadow).append(", ").append(fragmentPosition ? FRAGMENT_POSITION : "vec3(0.0)").append(");\n");
        // on a shared program, the stitches and their calls only where it draws their target: everywhere
        // else the inputs pass through untouched and the texel as sampled
        String open = shape.guard == null ? "" : "#if " + shape.guard + "\n";
        String close = shape.guard == null ? "" : "#endif\n";
        vertexCode.append(open);
        fragmentCode.append(open);
        run.append(open);
        texel.append(open);

        for (Stitch s : use) {
            Map<String, String> names = new HashMap<>();
            String p = "stitch_" + s.prefix() + "_";
            for (Stitch.Varying v : s.varyings()) {
                names.put(v.name(), p + v.name());
                String layout = shape.layouts ? "layout(location = " + location++ + ") " : "";
                String flat = v.flat() ? "flat " : "";
                varyingsOut.append(layout).append(flat).append("out ").append(v.type()).append(' ').append(p).append(v.name()).append(";\n");
                varyingsIn.append(layout).append(flat).append("in ").append(v.type()).append(' ').append(p).append(v.name()).append(";\n");
            }
            if (s.vertex() != null) {
                List<Token> st = Glsl.tokens(s.vertex());
                for (String n : Glsl.declared(st)) {
                    names.putIfAbsent(n, p + n);
                }
                Glsl.rename(st, names);
                vertexCode.append("// ").append(s.id()).append('\n').append(Glsl.join(st)).append('\n');
                run.append("    ").append(p).append("stitch_vertex(v);\n");
            }
            if (s.fragment() != null) {
                List<Token> st = Glsl.tokens(s.fragment());
                Map<String, String> fnames = new HashMap<>(names);
                Set<String> own = new java.util.HashSet<>();
                for (String n : Glsl.declared(st)) {
                    own.add(n);
                    fnames.putIfAbsent(n, p + n);
                }
                Glsl.rename(st, fnames);
                fragmentCode.append("// ").append(s.id()).append('\n').append(Glsl.join(st)).append('\n');
                if (own.contains("stitch_texel")) {
                    texel.append("    texel = ").append(p).append("stitch_texel(f, texel);\n");
                }
                if (finalColor && own.contains("stitch_final")) {
                    finals.append("    if (").append(p).append("stitch_final(c)) {\n        return true;\n    }\n");
                }
            }
            applied.add(s.id());
        }
        vertexCode.append(close);
        fragmentCode.append(close);
        run.append(close);
        texel.append(close);
        for (String[] f : FIELDS) {
            run.append("    stitch_").append(f[0]).append(" = v.").append(f[0]).append(";\n");
        }
        run.append("    stitch_hidden = v.hidden;\n");
        if (fragmentPosition) {
            run.append("    ").append(FRAGMENT_POSITION).append(" = v.position;\n");
        }
        run.append("}\n");
        texel.append("    return texel;\n}\n");
        vertexCode.append(run);
        fragmentCode.append(texel);
        // the first stitch to claim a fragment draws it in its own colour, before the program does anything
        String finalCall = null;
        if (finals.length() > 0) {
            fragmentCode.append("bool stitch_final_all(out vec4 c) {\n").append(open).append(finals).append(close)
                .append("    c = vec4(0.0);\n    return false;\n}\n");
            if (overlay) {
                fragmentCode.append("bool stitch_to_overlay(vec4 color, float layer) {\n    ").append(shape.overlayWrite.strip()).append("\n}\n");
            }
            finalCall = "\n    {\n        vec4 stitch_final_color;\n        if (stitch_final_all(stitch_final_color)) {\n"
                + (overlay ? "            if (" + OVERLAY_LAYER + " >= 0.0 && stitch_to_overlay(stitch_final_color, " + OVERLAY_LAYER + ")) {\n"
                    + "                discard;\n            }\n" : "")
                + shape.finalWrite.strip().replace("$C", "stitch_final_color")
                + (shape.finalAtEnd ? "\n        }\n    }\n" : "\n            return;\n        }\n    }");
        }

        String vertexFirst = shape.varyingsFirst ? varyingsOut.toString() : "";
        String fragmentFirst = shape.varyingsFirst ? varyingsIn.toString() : "";
        String wovenVertex = vertex == null ? null : weaveVertex(vt, shape, vertexTop + vertexFirst,
            (shape.varyingsFirst ? "" : varyingsOut) + vertexCode.toString(), screen);
        String wovenFragment = fragment == null ? null : weaveFragment(ft, shape, fragmentTop + fragmentFirst,
            (shape.varyingsFirst ? "" : varyingsIn) + fragmentCode.toString(), depth, finalCall, shape.finalAtEnd);
        return new Woven(wovenVertex, wovenFragment, applied, skipped);
    }

    private static final String STRUCTS = """
        struct StitchVertex {
            vec3 position;
            vec2 uv;
            vec4 color;
            vec3 normal;
            ivec2 light;
            ivec2 overlay;
            int corner;
            bool hidden;
        };
        struct StitchFragment {
            vec2 uv;
            bool shadow;
            vec3 position;
        };
        """;

    /** The fragment's point in the vertex's position space, handed over by the reader (fragment_position). */
    private static final String FRAGMENT_POSITION = "stitch_fragment_position";

    /** The layer the vertex was put on the screen at, or -1 where it wasn't, for the overlay. */
    private static final String OVERLAY_LAYER = "stitch_overlay_layer";

    private static String helpers(ProgramShape shape, boolean vertex, boolean quad, boolean tangent) {
        StringBuilder out = new StringBuilder();
        if (shape.capabilities.contains("texture_size")) {
            out.append("ivec2 stitch_texture_size() { return textureSize(").append(shape.sampler).append(", 0); }\n");
            out.append("vec4 stitch_texel_fetch(ivec2 p) { return texelFetch(").append(shape.sampler).append(", p, 0); }\n");
        }
        if (vertex) {
            out.append("bool stitch_in_screen() { return ").append(shape.inScreen).append("; }\n");
        }
        if (vertex && shape.corner != null) {
            out.append("int stitch_corner_index() { return ").append(shape.corner).append("; }\n");
        }
        if (vertex && shape.up != null) {
            out.append("vec3 stitch_up() { return ").append(shape.up).append("; }\n");
            out.append("float stitch_handedness() { return ").append(shape.handedness).append("; }\n");
        }
        if (vertex && shape.vertexIndex != null) {
            out.append("int stitch_vertex_index() { return ").append(shape.vertexIndex).append("; }\n");
        }
        if (vertex && tangent && shape.tangent != null) {
            out.append("vec4 stitch_tangent() { return ").append(shape.tangent).append("; }\n");
        }
        if (vertex && quad) {
            out.append(QUAD.replace("$POSITION", shape.quadPosition).replace("$UV", shape.quadUv)
                .replace("$ID", shape.quadId));
        }
        return out.toString();
    }

    /**
     * A quad's four corners, as submitted, shared between its vertices by subgroup shuffles: only where the
     * four sit in one subgroup in order (their vertex ids say so), else false.
     */
    private static final String QUAD = """
        bool stitch_quad_corners(out vec3 position[4], out vec2 uv[4]) {
        #if defined(GL_KHR_shader_subgroup_shuffle) && defined(GL_KHR_shader_subgroup_basic)
            int c = stitch_corner_index();
            int id = $ID;
            uint lane = gl_SubgroupInvocationID;
            bool ok = c >= 0 && lane >= uint(c) && lane - uint(c) + 3u < gl_SubgroupSize;
            for (int i = 0; i < 4; i++) {
                uint from = ok ? lane - uint(c) + uint(i) : lane;
                position[i] = subgroupShuffle(vec3($POSITION), from);
                uv[i] = subgroupShuffle(vec2($UV), from);
                ok = ok && subgroupShuffle(id, from) == id - c + i;
            }
            return ok;
        #else
            for (int i = 0; i < 4; i++) {
                position[i] = vec3(0.0);
                uv[i] = vec2(0.0);
            }
            return false;
        #endif
        }
        """;

    /** What a uniform reads where the reader can't give it: no time passes, the screen is one pixel. */
    private static final Map<String, String> UNIFORM_FALLBACKS = Map.of("game_time", "0.0", "screen_size", "vec2(1.0)");

    /**
     * What the uniforms the stitches use read, declared in one stage where it isn't already. An include
     * is always added: the program's own may sit in a block its defines leave out, and includes are
     * guarded against a second copy.
     */
    private static String declarations(ProgramShape shape, Set<String> names, List<Token> tokens, String source) {
        StringBuilder out = new StringBuilder();
        for (String name : names) {
            ProgramShape.Uniform u = shape.uniforms.get(name);
            if (u == null) {
                continue;
            }
            String declaration = u.declaration().strip();
            if (declaration.startsWith("#")) {
                if (!Glsl.declaresUniform(tokens, u.reads())) {
                    out.append(declaration).append('\n');
                }
                continue;
            }
            // each line on its own: the program may declare some of what it reads and not the rest
            for (String line : declaration.split("\n")) {
                String[] words = line.replace(";", "").trim().split("\\s+");
                if (!line.isBlank() && !Glsl.declaresUniform(tokens, words[words.length - 1])
                    && (source == null || !source.contains(line.strip()))) {
                    out.append(line.strip()).append('\n');
                }
            }
        }
        return out.toString();
    }

    /**
     * The uniforms the stitches use: each a macro, stitch_&lt;name&gt;, for the reader's expression, or for
     * its fallback where the reader has none, so the stitch still applies, standing still.
     */
    private static String macros(ProgramShape shape, Set<String> names) {
        StringBuilder out = new StringBuilder();
        // what this program can give, for stitches that use a capability where it's there
        for (String c : new java.util.TreeSet<>(shape.capabilities)) {
            out.append("#define STITCH_HAS_").append(c.toUpperCase(java.util.Locale.ROOT)).append('\n');
        }
        for (String name : names) {
            ProgramShape.Uniform u = shape.uniforms.get(name);
            out.append("#define stitch_").append(name).append(" (")
                .append(u == null ? UNIFORM_FALLBACKS.get(name) : u.expression()).append(")\n");
        }
        return out.toString();
    }

    private static String weaveVertex(List<Token> tokens, ProgramShape shape, String top, String beforeMain, boolean screen) {
        // every read of an input, outside its declaration, reads the stitched global instead
        Map<String, String> reads = new HashMap<>();
        for (Map.Entry<String, String> e : shape.inputs.entrySet()) {
            if (e.getValue().matches("[A-Za-z_][A-Za-z0-9_]*")) {
                reads.put(e.getValue(), "stitch_" + e.getKey());
            }
        }
        List<int[]> declarations = Glsl.inputs(tokens);
        int[] main = Glsl.main(tokens);
        if (main == null) {
            throw new IllegalArgumentException("the vertex shader has no main");
        }
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() != Kind.IDENT || !reads.containsKey(t.text())) {
                continue;
            }
            boolean declaring = false;
            for (int[] d : declarations) {
                if (i >= d[0] && i <= d[1]) {
                    declaring = true;
                    break;
                }
            }
            // inside stitch_run (added below) the inputs are read as they are; elsewhere, stitched
            if (!declaring) {
                tokens.set(i, new Token(Kind.IDENT, reads.get(t.text())));
            }
        }
        // the end of main first (its indexes come after the others)
        String end = "    if (stitch_hidden) {\n        gl_Position = vec4(-2.0, -2.0, -2.0, 1.0);\n    }\n";
        if (screen) {
            // a vertex a stitch put on the screen goes there, whatever the program did with it
            end = "    if (stitch_on_screen) {\n        gl_Position = stitch_screen_position;\n    }\n" + end;
        }
        tokens.add(main[1], new Token(Kind.SPACE, end));
        tokens.add(main[0] + 1, new Token(Kind.SPACE, "\n    stitch_run();"));
        int mainStatement = statementStart(tokens, main[0]);
        tokens.add(mainStatement, new Token(Kind.SPACE, beforeMain + "\n"));
        tokens.add(topInsertion(tokens), new Token(Kind.SPACE, top));
        String out = Glsl.join(tokens);
        if (shape.vertexHeader != null) {
            out = out.replaceFirst("(?m)^#version[^\\n]*", java.util.regex.Matcher.quoteReplacement(shape.vertexHeader.strip()));
        }
        return out;
    }

    private static String weaveFragment(List<Token> tokens, ProgramShape shape, String top, String beforeMain, boolean depth,
                                        String finalCall, boolean finalAtEnd) {
        List<Glsl.Call> calls = Glsl.calls(tokens, shape.textureFunctions, shape.sampler);
        // declared at the top: the function goes in before main, and a program may sample in a function above
        // that (BSL's end portal)
        if (shape.mainIsWrapper || !calls.isEmpty()) {
            top += "vec4 stitch_texel_all(vec4 texel, vec2 uv);\n";
        }
        // from the last, so earlier indexes stay right
        for (int c = calls.size() - 1; c >= 0; c--) {
            Glsl.Call call = calls.get(c);
            String uv = Glsl.join(new ArrayList<>(tokens.subList(call.comma() + 1, uvEnd(tokens, call))));
            tokens.add(call.close() + 1, new Token(Kind.SPACE, ", vec2(" + uv.strip() + "))"));
            tokens.add(call.name(), new Token(Kind.SPACE, "stitch_texel_all("));
        }
        int[] main = Glsl.main(tokens);
        if (main == null) {
            throw new IllegalArgumentException("the fragment shader has no main");
        }
        if (depth) {
            // every fragment that reaches the end writes a depth: the stitch's surface, or its own. Only where
            // the stitches are: a depth write costs early depth testing, which the rest of a shared program keeps
            String write = "    gl_FragDepth = stitch_depth_set ? stitch_depth_of(stitch_depth_position) : gl_FragCoord.z;\n";
            if (shape.guard != null) {
                write = "\n#if " + shape.guard + "\n" + write + "#endif\n";
            }
            tokens.add(main[1], new Token(Kind.SPACE, write));
        }
        if (finalCall != null) {
            // at the end: main[1] is its closing brace, before which the depth (above) went first
            tokens.add(finalAtEnd ? main[1] : main[0] + 1, new Token(Kind.SPACE, finalCall));
        }
        tokens.add(statementStart(tokens, main[0]), new Token(Kind.SPACE, beforeMain + "\n"));
        if (!top.isEmpty()) {
            tokens.add(topInsertion(tokens), new Token(Kind.SPACE, "\n" + top));
        }
        return Glsl.join(tokens);
    }

    /** The end of the call's uv argument: its next top-level comma (a bias or lod) or its ')'. */
    private static int uvEnd(List<Token> tokens, Glsl.Call call) {
        int depth = 0;
        for (int j = call.comma() + 1; j < call.close(); j++) {
            Token t = tokens.get(j);
            if (t.is("(") || t.is("[")) {
                depth++;
            } else if (t.is(")") || t.is("]")) {
                depth--;
            } else if (depth == 0 && t.is(",")) {
                return j;
            }
        }
        return call.close();
    }

    /** Where the top-level statement holding this index starts: after the previous ';' or '}' at depth 0. */
    private static int statementStart(List<Token> tokens, int index) {
        for (Glsl.Statement s : Glsl.statements(tokens)) {
            if (s.start() <= index && (s.bodyClose() >= index || s.end() >= index)) {
                return s.start();
            }
        }
        return index;
    }

    /** Just after the #version and #extension lines at the top, where declarations may start. */
    private static int topInsertion(List<Token> tokens) {
        int at = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.DIRECTIVE) {
                String d = t.text().substring(1).trim();
                if (d.startsWith("version") || d.startsWith("extension")) {
                    at = i + 1;
                }
                continue;
            }
            if (!t.blank()) {
                break;
            }
        }
        return at;
    }

    /** Stitches for a target from several packs, in pack order (lowest first) then each pack's order. */
    public static List<Stitch> forTarget(List<Stitch> stitches, String target) {
        List<Stitch> out = new ArrayList<>();
        for (Stitch s : stitches) {
            if (s.targets().contains(target)) {
                out.add(s);
            }
        }
        return out;
    }

    /** The capabilities a set of stitches needs, for readers deciding whether to bother. */
    public static Set<String> required(List<Stitch> stitches) {
        Set<String> out = new java.util.TreeSet<>();
        for (Stitch s : stitches) {
            out.addAll(s.requires());
        }
        return out;
    }
}
