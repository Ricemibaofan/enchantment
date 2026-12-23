#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;

out vec4 fragColor;

void main() {
    // Sample the armour's own texture only to recover its alpha, then discard transparent texels: this masks the
    // extruded shell down to the painted armour silhouette, so a chestplate's arm cube outlines just the sleeve and
    // the bare forearm area leaves nothing behind. The emitted colour is vertexColor (the submitted tint), i.e. a
    // flat outline colour -- NOT the texture colour. Threshold is hardcoded (not behind a shader define) so the cutout
    // always runs even if the pipeline's ALPHA_CUTOUT define is not injected into this custom shader.
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    // 直接输出纯色 tint，不套雾：对天空/水面等亮背景也不会被雾色冲淡，保持实心线。
    fragColor = vertexColor;
}
