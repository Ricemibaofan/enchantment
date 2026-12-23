#version 330

#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

in vec2 glintCoord;
in vec2 maskCoord;

out vec4 fragColor;

void main() {
    // 形状遮罩取自盔甲 layer 贴图自己的 alpha：与本体 cutout 同一张、同一批 UV、同一阈值（0.1），
    // 遮罩边缘与本体轮廓逐像素重合。本体剪影外的像素（描边环、贴图开口）在这里被 discard，
    // 于是深度判据可以放心放宽——它不再兼职“只画在本体上”的遮罩，只负责真实遮挡。
    if (texture(Sampler1, maskCoord).a < 0.1) {
        discard;
    }

    vec4 color = texture(Sampler0, glintCoord) * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    fragColor = vec4(color.rgb * GlintAlpha, color.a);
}
