package io.github.ashleythew.stitch.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * What a reader knows about the program it weaves into: where the vertex's inputs come from, which
 * sampler holds the albedo, and how to work out what stitches may ask for. Each reader (the compiler,
 * for Minecraft's core shaders; the mod, for Iris's or OptiFine's programs) describes its programs with
 * one of these.
 */
public final class ProgramShape {

    /** The program's input for each StitchVertex field, by name: position, uv, color, normal, light, overlay. */
    final Map<String, String> inputs = new LinkedHashMap<>();
    String sampler = "Sampler0";
    Set<String> textureFunctions = Set.of("texture");
    String corner = null;
    String up = null;
    String handedness = null;
    String inScreen = "false";
    /** Each uniform the reader can give, by its name in the spec (game_time, screen_size). */
    final Map<String, Uniform> uniforms = new LinkedHashMap<>();
    boolean shadow = false;
    boolean layouts = false;
    boolean varyingsFirst = false;
    boolean mainIsWrapper = false;
    String vertexHeader = null;
    String preamble = "";
    /** The vertex inputs a quad's corners are shared from (quad_corners), and the lines that enable it. */
    String quadPosition = null;
    String quadUv = null;
    String quadId = null;
    String quadExtensions = "";
    /** Directives the vertex shader needs at its top whatever the stitches use (extensions, and what they define). */
    String vertexExtensions = "";
    /** A GLSL expression for the quad's tangent (tangent), and what declares what it reads. */
    String tangent = null;
    String tangentDeclaration = null;
    /** A GLSL expression for the vertex's number in its draw (vertex_index). */
    String vertexIndex = null;
    /** The body of float stitch_depth_of(vec3 p): a point in position space to its window depth. */
    String depth = null;
    String depthDeclaration = null;
    /** The body of vec4 stitch_screen_clip(vec2 p, float layer): a point on the screen to its clip position. */
    String screen = null;
    /** A GLSL expression for the rotation from the world's axes to the view's (view_rotation). */
    String viewRotation = null;
    /** The body of stitch_eye_position() (eye_position), and what the fragment shader must declare for it. */
    String eye = null;
    String eyeDeclaration = null;
    /** Statements writing $C, a vec4, as the fragment's colour, as it is (final_color). */
    String finalWrite = null;
    /** Whether the final colour is written at the end of main, over what the program wrote, not at its start. */
    boolean finalAtEnd = false;
    /** What the fragment shader declares for an overlay the reader draws over the finished picture, or null for none. */
    String overlay = null;
    /** The body of bool stitch_to_overlay(vec4 color, float layer): puts it there and says whether it did. */
    String overlayWrite = null;
    /** A preprocessor condition true only where the program draws the stitches' target, or null for always. */
    String guard = null;
    final java.util.HashSet<String> capabilities = new java.util.HashSet<>();

    /** The program reads this StitchVertex field from that input (Position, vaPosition, gl_Vertex...). */
    public ProgramShape input(String field, String name) {
        inputs.put(field, name);
        return this;
    }

    /** The sampler holding the albedo (base colour), and the functions that sample it. */
    public ProgramShape albedo(String sampler, Set<String> functions) {
        this.sampler = sampler;
        this.textureFunctions = functions;
        capabilities.add("texture_size");
        return this;
    }

    /** A GLSL expression for the vertex's corner, 0-3 in Minecraft's quad order. */
    public ProgramShape corner(String expression) {
        this.corner = expression;
        capabilities.add("vertex_corner");
        return this;
    }

    /** GLSL expressions for up, in position's space, and the handedness of that space. */
    public ProgramShape orientation(String up, String handedness) {
        this.up = up;
        this.handedness = handedness;
        capabilities.add("orientation");
        return this;
    }

    /** A GLSL expression true when drawing into a screen. */
    public ProgramShape inScreen(String expression) {
        this.inScreen = expression;
        return this;
    }

    /**
     * A uniform from the spec's list (game_time, screen_size): the GLSL expression for it, and what declares
     * what that expression reads (a uniform line, or an import), added to each stage that doesn't already
     * declare the named uniform or carry the declaration.
     */
    public ProgramShape uniform(String name, String expression, String reads, String declaration) {
        uniforms.put(name, new Uniform(expression, reads, declaration));
        return this;
    }

    /** Its game_time is the world's, not only a clock that runs. */
    public ProgramShape worldTime() {
        capabilities.add("world_time");
        return this;
    }

    record Uniform(String expression, String reads, String declaration) {
    }

    /** Position is in model space (from 1.20.5; view space before). */
    public ProgramShape modelSpace() {
        capabilities.add("position_model_space");
        return this;
    }

    /** This is a shadow-pass program. */
    public ProgramShape shadow() {
        this.shadow = true;
        capabilities.add("shadow_pass");
        return this;
    }

    /** Its varyings need explicit layout locations. */
    public ProgramShape layouts(boolean layouts) {
        this.layouts = layouts;
        return this;
    }

    /**
     * Its varyings are matched by their order of declaration, and the program's stages needn't declare all of theirs
     * at the same point: the stitches' go before any of the program's, in both stages.
     */
    public ProgramShape varyingsFirst() {
        this.varyingsFirst = true;
        return this;
    }

    /**
     * The fragment shader's main only calls the program's own, which comes before it: what the program's code calls is
     * declared at the top, since it's defined just before main.
     */
    public ProgramShape mainIsWrapper() {
        this.mainIsWrapper = true;
        return this;
    }

    /** Text to put first in the vertex shader in place of its #version line (e.g. to raise the version). */
    public ProgramShape vertexHeader(String header) {
        this.vertexHeader = header;
        return this;
    }

    /** GLSL put before the helpers in the vertex shader: macros its expressions use. */
    /**
     * Directives put at the top of the vertex shader, before any declaration: extensions a reader's expressions
     * (its corner, its vertex index) need, and the macros they define.
     */
    public ProgramShape vertexExtensions(String directives) {
        this.vertexExtensions = directives;
        return this;
    }

        public ProgramShape preamble(String glsl) {
        this.preamble = glsl;
        return this;
    }

    /**
     * Each vertex can read its quad's four corners as submitted (position and uv inputs; id, the vertex's
     * index in the draw, checks the four are one quad), shared between
     * the quad's vertices by the extension lines given (put at the top of the vertex shader), where the
     * device has them: the stitch's stitch_quad_corners() says whether it did.
     */
    public ProgramShape quadCorners(String position, String uv, String id, String extensions) {
        this.quadPosition = position;
        this.quadUv = uv;
        this.quadId = id;
        this.quadExtensions = extensions;
        capabilities.add("quad_corners");
        return this;
    }

    /** A GLSL expression for the quad's tangent (xyz towards +u, w the handedness), and its declaration. */
    public ProgramShape tangent(String expression, String declaration) {
        this.tangent = expression;
        this.tangentDeclaration = declaration;
        capabilities.add("tangent");
        return this;
    }

    /** A GLSL expression for the vertex's index in its draw, counted from 0, or -1 where it can't be known. */
    public ProgramShape vertexIndex(String expression) {
        this.vertexIndex = expression;
        capabilities.add("vertex_index");
        return this;
    }

    /** The fragment function is told its point in the vertex's position space (fragment_position). */
    public ProgramShape fragmentPosition() {
        capabilities.add("fragment_position");
        return this;
    }

    /**
     * A stitch may set the depth of what it draws (fragment_depth): the body of a function from a point in
     * position space (p) to its window depth, and the uniforms it reads, declared where the fragment
     * shader doesn't already.
     */
    public ProgramShape fragmentDepth(String body, String declaration) {
        this.depth = body;
        this.depthDeclaration = declaration;
        capabilities.add("fragment_depth");
        return this;
    }

    /**
     * A stitch may put a vertex at a point on the screen, in front of the world (screen_position): the body
     * of a function from p (-1 to 1 across and up the screen) and a layer (higher in front) to the vertex's
     * clip position, which replaces the program's own at the end of its main.
     */
    public ProgramShape screenPosition(String body) {
        this.screen = body;
        capabilities.add("screen_position");
        return this;
    }

    /**
     * A stitch may draw a fragment in a colour of its own, as it is: no lighting, tint or fog (final_color).
     * The statements write $C (a vec4) as the fragment's colour; main returns after them.
     */
    public ProgramShape finalColor(String write) {
        return finalColor(write, false);
    }

    /**
     * As {@link #finalColor(String)}, written at the end of main instead (atEnd): over the colour the program lit,
     * its other outputs as it wrote them, for a renderer whose later passes read those (a shader pack).
     */
    public ProgramShape finalColor(String write, boolean atEnd) {
        this.finalWrite = write;
        this.finalAtEnd = atEnd;
        capabilities.add("final_color");
        return this;
    }

    /**
     * The reader draws a picture of its own over the finished one: a final colour (final_color) at a point the
     * stitch put on the screen (screen_position) goes there, and out of the program's own picture, so nothing the
     * renderer does to that later reaches it. The body is of a function from color and layer, true where it took
     * the fragment; where it doesn't, the program draws the fragment as without one.
     */
    public ProgramShape overlay(String declaration, String body) {
        this.overlay = declaration;
        this.overlayWrite = body;
        return this;
    }

    /**
     * Where the eye is in the position space (eye_position), in both stages: the body of a function returning
     * it, and the uniforms it reads, declared where the fragment shader doesn't already. A renderer that moves
     * the view in its matrices (Minecraft's view bobbing, in the projection) puts the eye off the space's
     * origin, so a ray from the eye through a point starts here.
     */
    public ProgramShape eyePosition(String body, String declaration) {
        this.eye = body;
        this.eyeDeclaration = declaration;
        capabilities.add("eye_position");
        return this;
    }

    /** A GLSL expression for the mat3 turning the world's axes to the view's (view_rotation). */
    public ProgramShape viewRotation(String expression) {
        this.viewRotation = expression;
        capabilities.add("view_rotation");
        return this;
    }

    /**
     * The program is shared with drawing outside the target (Minecraft's entity shader, which every entity
     * draws with, each with its own defines): the stitches go in only where this preprocessor condition holds,
     * so the rest compile as if there were none.
     */
    public ProgramShape guard(String condition) {
        this.guard = condition;
        return this;
    }

    public Set<String> capabilities() {
        return capabilities;
    }
}
