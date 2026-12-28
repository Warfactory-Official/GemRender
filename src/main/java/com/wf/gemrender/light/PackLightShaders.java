package com.wf.gemrender.light;

import com.wf.gemrender.GemRender;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dynamic lights in shader pack programs, patched before Iris or a Flywheel bridge transforms them. Irradiance -> the
 * pack's block light level (its own curve, bloom, exposure), light colour -> vertex tint by the dynamic share of the
 * light. Both are what a deferred pack stores, so forward and deferred packs take the same patch.
 */
public final class PackLightShaders {
    private static final Pattern COMMENT = Pattern.compile("//[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern VERSION = Pattern.compile("#version\\s+(\\d+)");
    private static final Pattern MAIN = Pattern.compile("void\\s+main\\s*\\(\\s*(?:void)?\\s*\\)\\s*\\{");
    private static final Pattern FUNCTION = Pattern.compile("\\b\\w+\\s+(\\w+)\\s*\\([^;{}()]*\\)\\s*\\{");
    private static final Pattern VARYING = Pattern.compile(
            "(?m)^[ \\t]*(?:(?:smooth|noperspective|centroid)\\s+)*(?:in|varying)\\s+(?:(?:lowp|mediump|highp)\\s+)?"
                    + "(vec2|vec3|vec4)\\s+([\\w\\s,]+);");
    private static final Pattern LIGHTMAP = Pattern.compile("\\bgl_MultiTexCoord[12]\\b");
    private static final Pattern COLOR = Pattern.compile("\\bgl_Color\\b");
    private static final Pattern VIEW_INVERSE = Pattern.compile("\\buniform\\s+mat4\\s[^;]*\\bgbufferModelViewInverse\\b[^;]*;");

    /** Output colour, light level. */
    private static final Pattern COMPUTE_FRAGMENT = Pattern.compile(
            "\\bclrwl_computeFragment\\s*\\([^;]*?,([^,;]+),\\s*(\\w+)\\s*,[^;]*;");
    private static final String CALL = "gemrender_packLight((gbufferModelViewInverse * vec4(_grl_viewPos, 1.0)).xyz, "
            + "mat3(gbufferModelViewInverse) * _grl_viewNormal, ";
    private static final String VIEW_POS = "_grl_viewPos";

    private static final boolean ENABLED =
            !"false".equalsIgnoreCase(System.getProperty("gemrender.packlights", "true"));

    private static final Set<String> REPORTED = new HashSet<>();

    private PackLightShaders() {
    }

    public record Stages(String vertex, String fragment) {
    }

    private record Varying(String type, String name, int end) {
    }

    /**
     * {@code null}: unlit by design (shadow pass, no lightmap), beyond patching (logged once), or lit already:
     * iris-flw-compat wraps the patched stages in a new {@code ProgramSource}.
     */
    @Nullable
    public static Stages patch(String program, @Nullable String vertex, @Nullable String fragment, boolean moreStages) {
        if (!ENABLED || vertex == null || fragment == null || !program.contains("gbuffers")
                || vertex.contains(VIEW_POS)) {
            return null;
        }
        boolean colorwheel = fragment.contains("clrwl_computeFragment");
        if (!colorwheel && !LIGHTMAP.matcher(vertex).find()) {
            return null;
        }
        if (moreStages) {
            return skip(program, "geometry or tessellation stage");
        }
        String vsh = blank(vertex);
        String fsh = blank(fragment);

        if (colorwheel) {
            return colorwheel(program, vertex, fragment, fsh);
        }

        Varying level = null;
        Varying tint = null;
        Set<String> lightmapSources = sources(vsh, LIGHTMAP);
        Set<String> colorSources = sources(vsh, COLOR);
        Matcher declared = VARYING.matcher(fsh);
        while (declared.find()) {
            for (String name : declared.group(2).split(",")) {
                Varying varying = new Varying(declared.group(1), name.strip(), declared.end());
                if (level == null && !varying.type.equals("vec3") && assigned(vsh, varying.name, lightmapSources)) {
                    level = varying;
                } else if (tint == null && !varying.type.equals("vec2") && assigned(vsh, varying.name, colorSources)) {
                    tint = varying;
                }
            }
        }
        if (level == null) {
            // Vertex stage uses the lightmap for something else, or the fragment stage never reads it.
            return skip(program, "no light level varying");
        }

        int at = tint == null ? level.end : Math.max(level.end, tint.end);
        Matcher inverse = VIEW_INVERSE.matcher(fsh);
        boolean inverseDeclared = inverse.find();
        if (inverseDeclared) {
            at = Math.max(at, inverse.end());
        }
        if (uses(fsh.substring(level.end, at), level.name)) {
            return skip(program, level.name + " read before gbufferModelViewInverse is declared");
        }
        if (tint != null && uses(fsh.substring(tint.end, at), tint.name)) {
            tint = null;
        }

        String litVertex = vertex(vertex);
        if (litVertex == null) {
            return skip(program, "no vertex main");
        }

        StringBuilder library = new StringBuilder(library(fsh, inverseDeclared));
        library.append("vec4 _grl_pack = ").append(CALL).append(level.name).append(".xy);\n")
                .append(level.type).append(" _grl_level = ").append(level.type).append("(_grl_pack.w, ")
                .append(level.name).append(level.type.equals("vec2") ? ".y" : ".yzw").append(");\n");
        String tail = rename(fragment.substring(at), level.name, "_grl_level");
        if (tint != null) {
            library.append(tint.type).append(" _grl_tint = ").append(tint.type).append("(_grl_pack.rgb * ")
                    .append(tint.name).append(".rgb").append(tint.type.equals("vec4") ? ", " + tint.name + ".a" : "")
                    .append(");\n");
            tail = rename(tail, tint.name, "_grl_tint");
        }
        if (REPORTED.add(program)) {
            GemRender.LOGGER.debug("Lights in {}: level {}, tint {}", program, level.name,
                    tint == null ? "none" : tint.name);
        }
        return new Stages(litVertex, fragment.substring(0, at) + library + tail);
    }

    /** Pack's Colorwheel programs: colour and light level come out of the call instead of varyings. */
    @Nullable
    private static Stages colorwheel(String program, String vertexSource, String fragment, String fsh) {
        Matcher compute = COMPUTE_FRAGMENT.matcher(fsh);
        Matcher main = MAIN.matcher(fsh);
        String vertex = vertex(vertexSource);
        if (vertex == null || !main.find() || !compute.find()) {
            return skip(program, "no Colorwheel fragment call");
        }
        Matcher inverse = VIEW_INVERSE.matcher(fsh);
        boolean declared = inverse.find() && inverse.end() <= main.start();
        String color = compute.group(1).strip();
        String light = compute.group(2);
        return new Stages(vertex, fragment.substring(0, main.start()) + library(fsh, declared)
                + fragment.substring(main.start(), compute.end())
                + "\n    vec4 _grl_pack = " + CALL + light + ");\n    " + light + ".x = _grl_pack.w;\n    "
                + color + ".rgb *= _grl_pack.rgb;\n" + fragment.substring(compute.end()));
    }

    /** {@code null}: no {@code main}. */
    @Nullable
    private static String vertex(String vsh) {
        Matcher main = MAIN.matcher(blank(vsh));
        if (!main.find()) {
            return null;
        }
        String out = storage(vsh, "out");
        return vsh.substring(0, main.start()) + out + " vec3 " + VIEW_POS + ";\n" + out + " vec3 _grl_viewNormal;\n"
                + vsh.substring(main.start(), main.end())
                + "\n    _grl_viewPos = (gl_ModelViewMatrix * gl_Vertex).xyz;\n"
                + "    _grl_viewNormal = gl_NormalMatrix * gl_Normal;\n" + vsh.substring(main.end());
    }

    private static String library(String fsh, boolean inverseDeclared) {
        String in = storage(fsh, "in");
        return "\n" + (inverseDeclared ? "" : "uniform mat4 gbufferModelViewInverse;\n") + in + " vec3 " + VIEW_POS + ";\n"
                + in + " vec3 _grl_viewNormal;\n" + LightShaders.packInclude();
    }

    @Nullable
    private static Stages skip(String program, String reason) {
        if (REPORTED.add(program)) {
            GemRender.LOGGER.info("Lights skip shader pack program {}: {}", program, reason);
        }
        return null;
    }

    private static String storage(String source, String modern) {
        Matcher version = VERSION.matcher(source);
        return version.find() && Integer.parseInt(version.group(1)) >= 130 ? modern : "varying";
    }

    /** {@code builtin} plus the functions whose body reads it. */
    private static Set<String> sources(String source, Pattern builtin) {
        Set<String> names = new LinkedHashSet<>();
        Matcher direct = builtin.matcher(source);
        while (direct.find()) {
            names.add(direct.group());
        }
        Matcher function = FUNCTION.matcher(source);
        while (function.find()) {
            if (!function.group(1).equals("main")
                    && builtin.matcher(source.substring(function.end(), bodyEnd(source, function.end()))).find()) {
                names.add(function.group(1));
            }
        }
        return names;
    }

    private static int bodyEnd(String source, int from) {
        int depth = 1;
        int at = from;
        while (depth > 0 && at < source.length()) {
            char c = source.charAt(at++);
            depth += c == '{' ? 1 : c == '}' ? -1 : 0;
        }
        return at;
    }

    private static boolean assigned(String source, String name, Set<String> from) {
        return !from.isEmpty() && Pattern.compile("(?<![\\w.])" + name + "(?:\\.\\w+)?\\s*=(?!=)[^;]*\\b(?:"
                + String.join("|", from) + ")\\b").matcher(source).find();
    }

    private static boolean uses(String source, String name) {
        return Pattern.compile("(?<![\\w.])" + name + "\\b").matcher(source).find();
    }

    private static String rename(String source, String name, String to) {
        Matcher matcher = Pattern.compile("(?<![\\w.])" + name + "\\b").matcher(blank(source));
        StringBuilder out = new StringBuilder(source.length());
        int copied = 0;
        while (matcher.find()) {
            out.append(source, copied, matcher.start()).append(to);
            copied = matcher.end();
        }
        return out.append(source, copied, source.length()).toString();
    }

    /** Comments spaced out, offsets kept. The comments themselves must survive: Iris reads draw buffers from them. */
    private static String blank(String source) {
        return COMMENT.matcher(source).replaceAll(match -> match.group().replaceAll("[^\\n]", " "));
    }
}
