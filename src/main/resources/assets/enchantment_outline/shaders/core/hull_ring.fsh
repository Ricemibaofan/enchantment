#version 330

#moj_import <minecraft:dynamictransforms.glsl>

// [Enchantment Outline] 链尾第三人称 / 展示框 / 掉落描边环的「等效 tonemap」支。
//
// 为什么要它：链尾在整条光影后链之后，环色是原始 sRGB 直写主帧缓冲；而第一人称环走 shaderHand 进 G-buffer，
// 被光影链按材质号 200 原色直通后再吃一遍 exposure + ACES（BUGS.md L303：ACES 对低饱和淡紫会提亮去饱和压向白）。
// 于是同一条配置色 #FFD7FF，第一人称淡白、第三人称原始偏深。这里在链尾对环色补一段同款线性化 + ACES + 反变换，
// 让链尾环屏幕值 ≈ 第一人称经后链的值，轮廓几何 / 深度 / 混合一律不动（仍是干净链尾基线，无 B10 的 bloom 内晕）。
//
// 代价（选项 B 固有）：Photon 的 exposure 是逐帧自动曝光（c19 读 colortex5.a），链尾拿不到，这里用固定常数
// RING_EXPOSURE 近似常态亮度；极暗 / 极亮场景下会与第一人称略偏。换光影包时曲线也可能不符。

in vec4 vertexColor;

out vec4 fragColor;

// 近似 Photon 自动曝光的固定倍率：调这一处即可整体提亮 / 压暗链尾环，向第一人称观感对齐。
// 1.0 时链尾环仍比第一人称暗（第一人称吃光影逐帧自动曝光，常态 >1），故先抬到 1.6。
const float RING_EXPOSURE = 1.6;

vec3 srgb_to_linear(vec3 c) {
    return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(vec3(0.04045), c));
}

vec3 linear_to_srgb(vec3 c) {
    return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(vec3(0.0031308), c));
}

// Narkowicz ACES 拟合（自包含，无需包内 AP0/AP1 矩阵），肩部行为与 Photon 的 ACES 接近。
vec3 aces_approx(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

void main() {
    vec4 color = vertexColor * ColorModulator;
    if (color.a == 0.0) {
        discard;
    }
    vec3 lin = srgb_to_linear(color.rgb) * RING_EXPOSURE;
    fragColor = vec4(linear_to_srgb(aces_approx(lin)), color.a);
}
