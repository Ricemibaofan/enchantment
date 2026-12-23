#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec2 UV0;

out vec2 glintCoord;
out vec2 maskCoord;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    // 与原版 core/glint.vsh 同一套算法：流光贴图按滚动后的图集坐标采样（保持流动动画），
    // 遮罩必须用未滚动的原始坐标，否则采到的是物品旁边别的贴图。
    glintCoord = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
    maskCoord = UV0;
}