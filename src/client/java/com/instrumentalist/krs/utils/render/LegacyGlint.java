package com.instrumentalist.krs.utils.render;

import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;
import org.joml.Matrix4f;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LegacyGlint {

    public static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("krs", "textures/misc/legacy_enchanted_glint.png");
    private static final Identifier LEGACY_PACK_TEXTURE = Identifier.withDefaultNamespace("textures/misc/enchanted_item_glint.png");
    private static final String VANILLA_PACK = "vanilla";

    private static volatile Identifier glintTexture = TEXTURE;

    private static final float ARMOR_SCALE = 0.16F;
    private static final float LEGACY_ARMOR_SCALE = 0.33333334F;

    private static final float ITEM_RED = 128.0F / 255.0F;
    private static final float ITEM_GREEN = 64.0F / 255.0F;
    private static final float ITEM_BLUE = 204.0F / 255.0F;
    private static final float ARMOR_RED = 0.5F * 0.76F;
    private static final float ARMOR_GREEN = 0.25F * 0.76F;
    private static final float ARMOR_BLUE = 0.8F * 0.76F;

    private static final Pattern GLINT_OUT = Pattern.compile("layout\\(location = (\\d+)\\) out vec2 texCoordGlint;");
    private static final Pattern GLINT_IN = Pattern.compile("layout\\(location = (\\d+)\\) in vec2 texCoordGlint;");
    private static final Pattern GLINT_ASSIGN = Pattern.compile("texCoordGlint = \\(TextureMat \\* vec4\\((\\w+), 0\\.0, 1\\.0\\)\\)\\.xy;");
    private static final String GLINT_SAMPLE = "vec4 glintColor = GlintAlpha * texture(GlintSampler, texCoordGlint);";
    private static final String GLINT_ADD = "color.rgb += glintColor.rgb * glintColor.rgb;";
    private static final String LEGACY_FLAG = "TextureMat[2][2] == 0.0";
    private static final String LEGACY_TINT = "vec3(TextureMat[2][0], TextureMat[2][1], TextureMat[2][3])";

    private LegacyGlint() {
    }

    public static void reload(ResourceManager manager) {
        if (manager.getResource(LEGACY_PACK_TEXTURE).isPresent())
            glintTexture = LEGACY_PACK_TEXTURE;
        else if (isPackTexture(manager, ItemFeatureRenderer.ENCHANTED_GLINT_ITEM))
            glintTexture = ItemFeatureRenderer.ENCHANTED_GLINT_ITEM;
        else if (isPackTexture(manager, ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR))
            glintTexture = ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR;
        else
            glintTexture = TEXTURE;
    }

    private static boolean isPackTexture(ResourceManager manager, Identifier location) {
        return manager.getResource(location).map(resource -> !VANILLA_PACK.equals(resource.sourcePackId())).orElse(false);
    }

    public static Identifier texture(Identifier location) {
        if (ItemFeatureRenderer.ENCHANTED_GLINT_ITEM.equals(location) || ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR.equals(location))
            return glintTexture;
        return location;
    }

    public static Matrix4f matrix(float scale) {
        long millis = Util.getMillis();

        if (scale == ARMOR_SCALE) {
            float ticks = (float) ((millis % 3600000L) / 50.0D);
            return pack(armorLayer(0, ticks), armorLayer(1, ticks), ARMOR_RED, ARMOR_GREEN, ARMOR_BLUE);
        }

        float phase0 = (float) (millis % 3000L) / 3000.0F;
        float phase1 = (float) (millis % 4873L) / 4873.0F;
        Matrix4f layer0 = new Matrix4f().scale(scale).translate(phase0 / scale, 0.0F, 0.0F).rotateZ((float) Math.toRadians(-50.0D));
        Matrix4f layer1 = new Matrix4f().scale(scale).translate(-phase1 / scale, 0.0F, 0.0F).rotateZ((float) Math.toRadians(10.0D));
        return pack(layer0, layer1, ITEM_RED, ITEM_GREEN, ITEM_BLUE);
    }

    private static Matrix4f armorLayer(int i, float ticks) {
        return new Matrix4f()
                .scale(LEGACY_ARMOR_SCALE)
                .rotateZ((float) Math.toRadians(30.0F - (float) i * 60.0F))
                .translate(0.0F, ticks * (0.001F + (float) i * 0.003F) * 20.0F, 0.0F);
    }

    private static Matrix4f pack(Matrix4f a, Matrix4f b, float red, float green, float blue) {
        return new Matrix4f(
                a.m00(), a.m01(), b.m00(), b.m01(),
                a.m10(), a.m11(), b.m10(), b.m11(),
                red, green, 0.0F, blue,
                a.m30(), a.m31(), b.m30(), b.m31());
    }

    public static String patchShader(String path, String source) {
        return switch (path) {
            case "shaders/core/item.vsh", "shaders/core/entity.vsh" -> patchVertex(source);
            case "shaders/core/item.fsh", "shaders/core/entity.fsh" -> patchFragment(source);
            case "shaders/core/glint.vsh" -> patchGlintVertex(source);
            case "shaders/core/glint.fsh" -> patchGlintFragment(source);
            default -> source;
        };
    }

    private static String patchVertex(String source) {
        Matcher out = GLINT_OUT.matcher(source);
        if (!out.find() || !GLINT_ASSIGN.matcher(source).find()) return source;

        int location = Integer.parseInt(out.group(1)) + 1;
        String patched = out.replaceFirst(Matcher.quoteReplacement(out.group() + "\nlayout(location = " + location + ") out vec2 texCoordGlint2;"));
        return GLINT_ASSIGN.matcher(patched).replaceAll("texCoordGlint = (TextureMat * vec4($1, 0.0, 1.0)).xy;\n    texCoordGlint2 = (TextureMat * vec4($1, 0.0, 1.0)).zw;");
    }

    private static String patchFragment(String source) {
        Matcher in = GLINT_IN.matcher(source);
        int sample = source.indexOf(GLINT_SAMPLE);
        int add = source.indexOf(GLINT_ADD);
        if (!in.find() || sample < 0 || add < sample) return source;

        int location = Integer.parseInt(in.group(1)) + 1;
        String vanilla = source.substring(sample, add + GLINT_ADD.length());
        String legacy = "if (" + LEGACY_FLAG + ") {"
                + "\n        vec3 legacyGlintTint = " + LEGACY_TINT + ";"
                + "\n#ifndef EMISSIVE"
                + "\n        legacyGlintTint *= lightMapColor.rgb;"
                + "\n#endif"
                + "\n        vec3 legacyGlint0 = texture(GlintSampler, texCoordGlint).rgb * legacyGlintTint;"
                + "\n        vec3 legacyGlint1 = texture(GlintSampler, texCoordGlint2).rgb * legacyGlintTint;"
                + "\n        color.rgb += legacyGlint0 * legacyGlint0 + legacyGlint1 * legacyGlint1;"
                + "\n    } else {"
                + "\n    " + vanilla
                + "\n    }";

        String patched = in.replaceFirst(Matcher.quoteReplacement(in.group() + "\nlayout(location = " + location + ") in vec2 texCoordGlint2;"));
        return patched.replace(vanilla, legacy);
    }

    private static String patchGlintVertex(String source) {
        String out = "layout(location = 2) out vec2 texCoord0;";
        String assign = "texCoord0 = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;";
        if (!source.contains(out) || !source.contains(assign)) return source;

        return source
                .replace(out, out + "\nlayout(location = 3) out vec2 texCoordGlint2;")
                .replace(assign, assign + "\n    texCoordGlint2 = (TextureMat * vec4(UV0, 0.0, 1.0)).zw;");
    }

    private static String patchGlintFragment(String source) {
        String in = "layout(location = 2) in vec2 texCoord0;";
        String output = "fragColor = vec4(color.rgb * fade, color.a);";
        if (!source.contains(in) || !source.contains(output)) return source;

        return source
                .replace(in, in + "\nlayout(location = 3) in vec2 texCoordGlint2;")
                .replace(output, "vec3 glintColor = color.rgb * fade;"
                        + "\n    if (" + LEGACY_FLAG + ") {"
                        + "\n        float legacyFade = 1.0 - total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);"
                        + "\n        vec3 legacyGlintTint = " + LEGACY_TINT + " * legacyFade;"
                        + "\n        vec3 legacyGlint0 = texture(Sampler0, texCoord0).rgb * legacyGlintTint;"
                        + "\n        vec3 legacyGlint1 = texture(Sampler0, texCoordGlint2).rgb * legacyGlintTint;"
                        + "\n        glintColor = sqrt(legacyGlint0 * legacyGlint0 + legacyGlint1 * legacyGlint1);"
                        + "\n    }"
                        + "\n    fragColor = vec4(glintColor, color.a);");
    }
}
