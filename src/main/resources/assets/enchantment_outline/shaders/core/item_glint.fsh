#version 330

#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

in vec2 glintCoord;
in vec2 maskCoord;

out vec4 fragColor;

// [Enchantment Glint] 整支流光的强度。本层画的是链尾那一支（第三人称手持 / 展示框 / 掉落），
// 光影包的 gbuffers_armor_glint 画的是链上那一支（第一人称），两边必须用同一个值，
// 只改一边就会重新变成两个视角一强一弱。
const float GLINT_BOOST = 1.3;

void main() {
    // 形状遮罩取自物品自己贴图的 alpha（原版 GLINT 管线用的是“深度与本体重绘逐位相等”这套遮罩，
    // 开光影时两个 program 光栅化出的深度对不上，掠射角整片判失败 → 流光忽有忽无）。阈值与本体 cutout 一致，
    // 遮罩边缘才能和本体轮廓重合。
    if (texture(Sampler1, maskCoord).a < 0.1) {
        discard;
    }

    vec4 color = texture(Sampler0, glintCoord) * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    fragColor = vec4(color.rgb * GLINT_BOOST, color.a);
}
