#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec2 UV0;

out vec2 glintCoord;
out vec2 maskCoord;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    // 朝相机方向挤一个“稳定大于 ulp 噪声、远小于任何物理重叠”的量（裁剪空间按 w 缩放 = 线性深度 1/1000 块）：
    // 原版流光的遮罩是 EQUAL 深度判据——要求流光深度与本体管线写进缓冲的深度**逐位相等**。补画路线里本体与
    // 流光走两个 program，同一条三角带的光栅化深度存在 ±1ulp 舍入差，接缝/掠射角（深度梯度大）处偏差最明显
    // → EQUAL 成片判失败，表现为“流光片状、断在两面交接处”（关光影同样发生，实测 2026-11-06）。
    // 前推后流光面恒比本体平面近，配套的 LESS_OR_EQUAL 判据下等地带与噪声带全过（接缝连续）；
    // 真实遮挡（另一件盔甲/前景盖住，深度差 ≥ 物理重叠）仍远小于缓冲值而被正常剪剔（不漏画）。
    gl_Position.z -= 0.001 * gl_Position.w;

    // 与原版 core/glint.vsh 同一套算法：流光贴图按滚动后的坐标采样（保持流动动画），
    // 遮罩必须用未滚动的原始 UV——盔甲部件的 UV0 直接映射到自己的 layer 贴图。
    glintCoord = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
    maskCoord = UV0;
}
