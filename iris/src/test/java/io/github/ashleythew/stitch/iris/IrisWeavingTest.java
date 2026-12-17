package io.github.ashleythew.stitch.iris;

import io.github.ashleythew.stitch.core.Stitch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisWeavingTest {

    private enum Stage {
        VERTEX, FRAGMENT
    }

    private static final Map<Stage, String> PROGRAM = Map.of(
        Stage.VERTEX, """
            #version 330 core
            in vec3 iris_Position;
            in vec2 iris_UV0;
            out vec2 texcoord;
            void main() {
                texcoord = iris_UV0;
                gl_Position = vec4(iris_Position, 1.0);
            }
            """,
        Stage.FRAGMENT, """
            #version 330 core
            uniform sampler2D gtexture;
            in vec2 texcoord;
            layout(location = 0) out vec4 iris_FragData0;
            void main() {
                iris_FragData0 = texture(gtexture, texcoord);
            }
            """
    );

    private static Stitch stitch(String body) {
        return Stitch.read("test:s", "{\"format\": 1, \"targets\": [\"text_world\"], \"vertex\": \"test:v\"}",
            Map.of("test:v", "void stitch_vertex(inout StitchVertex v) { " + body + " }")::get);
    }

    @AfterEach
    void restore() {
        IrisWeaving.stitches(List::of);
        IrisWeaving.lastWoven = null;
        IrisWeaving.active = IrisReload::active;
        IrisWeaving.reload = IrisReload::reload;
    }

    @Test
    void reloadsWhenStitchesChangeAndShadersAreActive() {
        AtomicReference<List<Stitch>> current = new AtomicReference<>(List.of());
        AtomicBoolean active = new AtomicBoolean(true);
        AtomicInteger reloads = new AtomicInteger();
        IrisWeaving.stitches(current::get);
        IrisWeaving.active = active::get;
        IrisWeaving.reload = () -> {
            reloads.incrementAndGet();
            IrisWeaving.weave("text", PROGRAM);
        };

        // before Iris has built any program, a resource pack reload does nothing
        current.set(List.of(stitch("")));
        IrisWeaving.reloaded();
        assertEquals(0, reloads.get());

        // initial pipeline built with no stitches (pack loaded later)
        current.set(List.of());
        IrisWeaving.weave("text", PROGRAM);

        // unrelated resource pack reload: still no stitches, no shader reload
        IrisWeaving.reloaded();
        assertEquals(0, reloads.get());

        // resource pack with a stitch is enabled -> triggers Iris reload
        current.set(List.of(stitch("")));
        IrisWeaving.reloaded();
        assertEquals(1, reloads.get());

        // reloading again with the same stitch is a no-op
        IrisWeaving.reloaded();
        assertEquals(1, reloads.get());

        // editing the stitch's GLSL content triggers another reload
        current.set(List.of(stitch("v.hidden = true;")));
        IrisWeaving.reloaded();
        assertEquals(2, reloads.get());

        // removing the pack triggers a reload back to clean shaders
        current.set(List.of());
        IrisWeaving.reloaded();
        assertEquals(3, reloads.get());

        // with shaders disabled, changing stitches does not reload Iris
        active.set(false);
        current.set(List.of(stitch("")));
        IrisWeaving.reloaded();
        assertEquals(3, reloads.get());
    }

    @Test
    void titleScreenReloadDoesNotRepeatUntilPipelineIsRebuilt() {
        AtomicReference<List<Stitch>> current = new AtomicReference<>(List.of());
        AtomicInteger reloads = new AtomicInteger();
        IrisWeaving.stitches(current::get);
        IrisWeaving.active = () -> true;
        // on the title screen Iris.reload() destroys the pipeline without immediately re-weaving
        IrisWeaving.reload = reloads::incrementAndGet;

        IrisWeaving.weave("text", PROGRAM);
        current.set(List.of(stitch("")));
        IrisWeaving.reloaded();
        assertEquals(1, reloads.get());

        // a second pack change before entering a world doesn't trigger another reload
        current.set(List.of(stitch("v.hidden = true;")));
        IrisWeaving.reloaded();
        assertEquals(1, reloads.get());
    }
}
