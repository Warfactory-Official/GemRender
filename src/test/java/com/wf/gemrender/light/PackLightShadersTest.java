package com.wf.gemrender.light;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PackLightShadersTest {
    private static final String VERTEX = """
            #version 130
            out vec2 texCoord;
            out vec2 lmCoord;
            out vec4 glColorRaw;
            vec2 GetLightMapCoordinates() {
                return (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
            }
            void main() {
                texCoord = gl_MultiTexCoord0.xy;
                lmCoord = GetLightMapCoordinates();
                glColorRaw = gl_Color;
                gl_Position = ftransform();
            }
            """;
    private static final String FRAGMENT = """
            #version 130
            uniform mat4 gbufferModelViewInverse;
            in vec2 texCoord;
            in vec2 lmCoord;
            in vec4 glColorRaw;
            uniform sampler2D tex;
            vec4 glColor = glColorRaw;
            void main() {
                gl_FragData[0] = texture2D(tex, texCoord) * glColor * lmCoord.x;
            }
            """;

    private static PackLightShaders.Stages patch(String vertex, String fragment) {
        return PackLightShaders.patch("gbuffers_terrain", vertex, fragment, false);
    }

    @Test
    void globalInitialiserReadsTheTintedColour() {
        PackLightShaders.Stages lit = patch(VERTEX, FRAGMENT);
        assertThat(lit.vertex()).contains("out vec3 _grl_viewPos;", "_grl_viewPos = (gl_ModelViewMatrix * gl_Vertex).xyz;");
        assertThat(lit.fragment()).contains("in vec4 glColorRaw;", "vec4 glColor = _grl_tint;", "* _grl_level.x;")
                .doesNotContain("#define");
        assertThat(lit.fragment().indexOf("_grl_tint = ")).isLessThan(lit.fragment().indexOf("vec4 glColor = "));
        assertThat(lit.fragment().split("uniform mat4 gbufferModelViewInverse", -1)).hasSize(2);
    }

    @Test
    void oldGlslTakesVaryingsAndLateUniforms() {
        String vertex = VERTEX.replace("#version 130", "#version 120").replace("out vec", "varying vec")
                .replace("varying vec2 texCoord;\nvarying vec2 lmCoord;", "varying vec2 texCoord, lmCoord;");
        String fragment = """
                #version 120
                varying vec2 texCoord, lmCoord;
                varying vec4 glColorRaw;
                uniform float a; uniform mat4 gbufferProjectionInverse, gbufferModelViewInverse;
                void main() { gl_FragColor = glColorRaw * lmCoord.x; }
                """;
        PackLightShaders.Stages lit = patch(vertex, fragment);
        assertThat(lit.fragment()).contains("varying vec3 _grl_viewPos;", "gl_FragColor = _grl_tint * _grl_level.x;");
        assertThat(lit.fragment().indexOf("_grl_pack = ")).isGreaterThan(lit.fragment().indexOf("gbufferModelViewInverse;"));
    }

    @Test
    void colorwheelProgramIsLitAfterItsCall() {
        String fragment = """
                #version 130
                in vec2 texCoord;
                uniform sampler2D tex;
                void main() {
                    vec4 color = texture2D(tex, texCoord);
                    vec2 lmCoord; float ao; vec4 overlay;
                    clrwl_computeFragment(color, color, lmCoord, ao, overlay);
                    gl_FragData[0] = color * lmCoord.x;
                }
                """;
        PackLightShaders.Stages lit = PackLightShaders.patch("clrwl_gbuffers", VERTEX, fragment, false);
        assertThat(lit.fragment()).containsSubsequence("clrwl_computeFragment(", "lmCoord.x = _grl_pack.w;",
                "color.rgb *= _grl_pack.rgb;", "gl_FragData[0]");
    }

    @Test
    void drawBufferCommentSurvives() {
        String directive = "/* RENDERTARGETS: 1,2 lmCoord */";
        assertThat(patch(VERTEX, FRAGMENT.replace("void main() {", directive + "\nvoid main() {")).fragment())
                .contains(directive);
    }

    @Test
    void patchedStagesAreLeftAlone() {
        PackLightShaders.Stages lit = patch(VERTEX, FRAGMENT);
        assertThat(patch(lit.vertex(), lit.fragment())).isNull();
    }

    @Test
    void shadowAndLightmaplessProgramsAreLeftAlone() {
        assertThat(PackLightShaders.patch("shadow", VERTEX, FRAGMENT, false)).isNull();
        assertThat(patch(VERTEX.replace("gl_MultiTexCoord1", "gl_MultiTexCoord0"), FRAGMENT)).isNull();
    }
}
