#version 330

// [Enchantment Outline] 链尾「本体重绘」的屏幕拷贝支：开光影时，第三人称世界物品（手持 / 展示框 / 掉落）
// 的本体像素不再满亮重绘，而是原样取回光影后链已经合成好的那一帧画面（ScreenCopyStage 在画环之前
// 把主帧缓冲整幅拷进 Sampler0）。取回的本体与光影世界同源（延迟光照、tonemap、光影自己画的流光
// 都在里面），观感与第一人称一致；描边环本身仍是链尾原始色，一个像素都不经过光影。
//
// 像素来源的屏幕坐标：链尾把本体几何朝相机推了 0.02 格（压 TAA 抖动，闪烁补救不能丢），footprint 因此
// 绕视点中心胀大。gl_FragCoord 精确给出胀大后「这个像素落在屏幕哪里」，再按深度把 NDC 往中心收
// shrink = pushedDepth / (pushedDepth + 0.02)，即还原到没推时的真实屏幕位置，拷贝图像恰好撑满胀大的
// footprint、边缘采到的就是本体边缘。缩放只依赖 pushedDepth 这一个标量（顶点插值），屏幕位置本身
// 用 gl_FragCoord，绝不在顶点里预乘 shrink 到 clip.xy（非线性耦合会在斜向视角留缝，见 vsh）。
//
// 遮罩（Sampler1 = 物品图集）必须与旧配方里原版 cutout 重绘的 discard 完全一致（同一批 UV、同一阈值）：
// 剑这类斜向物品的环就活在 quad 矩形内的透明像素上，旧重绘靠 discard 让它们幸存；拷贝若整片矩形不透明
// 盖回去，环会被啃成残缺（2026-11-06 实测）。透明 texel 一律 discard，环保持原样。
uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

// 与 OutlineChainTail.BODY_DEPTH_BIAS 同值。
const float DEPTH_BIAS_TO_CAMERA = 0.02;

in vec2 maskCoord;
in float pushedDepth;

out vec4 fragColor;

void main() {
    if (texture(Sampler1, maskCoord).a < 0.1) {
        discard;
    }
    // gl_FragCoord 与拷贝纹理同为左下原点：归一化到 [0,1] 即命中自己那一个 texel（胀大后的位置）。
    vec2 ndc = gl_FragCoord.xy / textureSize(Sampler0, 0) * 2.0 - 1.0;
    float shrink = pushedDepth / (pushedDepth + DEPTH_BIAS_TO_CAMERA);
    fragColor = texture(Sampler0, ndc * shrink * 0.5 + 0.5);
}
