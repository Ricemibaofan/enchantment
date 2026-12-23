#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec2 UV0;

out vec2 maskCoord;
out float pushedDepth;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;
    maskCoord = UV0;

    // 推近后该点的视空间深度（正数）。fragment 用它还原 shrink（见 fsh）：屏幕位置一律交给
    // gl_FragCoord 精确给出，这里只把「按深度缩放多少」这一个标量传过去。绝不能把 shrink 乘进
    // clip.xy 再除 clip.w——shrink 是深度的非线性函数，耦合进可线性插值的 clip.xy 会在斜向 / 掠射
    // 视角（单 quad 深度跨度大）偏离逐像素真值，边缘残留一点间隙（2026-11-06 实测）。
    pushedDepth = -viewPos.z;
}
