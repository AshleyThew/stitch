package io.github.ashleythew.stitch.iris.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Applies each mixin only where its Iris class is there: Iris 1.6 (to Minecraft 1.19.4) lives in
 * net.coderbot.iris, Iris 1.7 on in net.irisshaders.iris, and without Iris neither applies. The classes
 * are looked for as resources, so nothing is loaded early.
 */
public final class IrisMixinPlugin implements IMixinConfigPlugin {

    private static final Set<String> APPLIED = ConcurrentHashMap.newKeySet();

    /** Whether this module's mixins went into that class, once it is loaded: one that doesn't fit is only logged. */
    public static boolean applied(String targetClassName) {
        return APPLIED.contains(targetClassName);
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return IrisMixinPlugin.class.getClassLoader().getResource(targetClassName.replace('.', '/') + ".class") != null;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        APPLIED.add(targetClassName.replace('/', '.'));
    }
}
