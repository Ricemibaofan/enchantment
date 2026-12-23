package com.outline.client.render.common.stage;

/**
 * 开光影时把「链前的环带在这儿」补记进<b>主深度缓冲</b>：同一份描边几何，只写深度、不写颜色。
 *
 * <p><b>要解决的错位</b>：链前那两格（第一人称手 · Iris 手部通道当场进 G-buffer；自己第二 / 三人称手持 ·
 * 主帧图 execute 之后当场进 G-buffer）落在光影链<b>之前</b>，而世界物品（展示框 / 掉落 / 别人手持）的环与
 * 本体重绘落在链<b>之后</b>（直接写主缓冲）。环按设计<b>不写深度</b>
 * ——写了深度，紧随其后的不透明本体重绘就抠不掉内半个带宽，描边当场退化成实心片（BUGS.md B3）——于是环带
 * 那些像素在主深度缓冲里留下的仍是「身后那面展示框」的深度。链尾重绘用的正是这份深度，展示框的本体重绘
 * 因此通过测试、把那一小段手环整块涂掉：这就是手持附魔物品与展示框附魔物品重叠处轮廓消失的机制。
 * 手部<b>本体</b>没有这个问题，因为本体走原版管线、写深度 —— 也据此可证手部通道用的深度附件就是主深度
 * （Iris 的 {@code HandRenderer} 只换投影矩阵，既不绑帧缓冲也不动深度范围，字节码实锤）。
 *
 * <p><b>做法</b>：彩色层画完「环 + 本体」之后，用同一份环几何、同一套当时 live 的矩阵，
 * 以「颜色写出掩码 0 + 深度写出 + {@code GREATER_THAN_OR_EQUAL}」再走一遍（见
 * {@code OutlineHullRenderTypes#handDepthMark()}），补的就是「环本来该有的那个深度」。判据不用
 * {@code ALWAYS}：手上也总有像素真的被更近的世界几何盖住（那里的环在手部那一趟就被剔了、本就没画出来），
 * {@code ALWAYS} 会把更<b>远</b>的值写进缓冲，链尾的遮挡判断随之全乱（轮廓穿墙）。反向深度约定下
 * （值越大越近，同 {@link OutlineChainTail#pushDepthBiasToCamera()}）GEQUAL 保证记号只赢过更远的东西。
 *
 * <p><b>已对齐 TAA 抖动</b>：深度记号管线（{@code HAND_DEPTH_MARK_PIPELINE}）已登记给 Iris 的
 * {@code BASIC_COLOR}，与彩色环（{@code SHADER_HAND_PIPELINE}）同一 shader key → 两趟拿到同一份
 * {@code gbuffers_basic.vsh} 里的 TAA 逐帧亚像素抖动 → 覆盖面逐像素对齐 → 悬垂像素不再产生。
 * 颜色写出掩码 0 由管线自身的 {@code ColorTargetState(mask=0)} 保证，与 {@code ArmorOutlineRenderTypes}
 * 的深度管线登记为 {@code ENTITIES_CUTOUT} 同一模式（已实测可行），记号不会把环色重新涂回剪影内。
 *
 * <p><b>边界</b>：记号只覆盖环带自身的投影（平面件是剪影边条，不是整块方形贴图区域），所以不会把展示框的
 * 轮廓在手物品「透明角落」处平白咬掉一块；本体内侧那圈不写深度的像素仍由已有本体深度保护。
 */
public final class HandDepthMark {
   private HandDepthMark() {
   }

   /** 在主深度缓冲上以「只写深度、不赢过已有近者」的方式补一遍给定几何；拿不到主目标的纹理视图时静默跳过。 */
   public static void stamp(Runnable geometry) {
      OutlineChainTail.runOnMainDepthBuffer(geometry);
   }

   /**
    * 同上，但用在<b>链前 · execute 之后</b>当场重放的时机（开光影 · 自己第二 / 三人称手持）：那时绑着的本来就是
    * 本体刚写完深度的那张 G-buffer，直接画即可。这里反而<b>不能</b>重绑：{@link
    * OutlineChainTail#runOnMainDepthBuffer(Runnable)} 会把绑定换成自建的那套并把视口改成主渲染目标的尺寸，
    * 于是当时那套绑定与缩放全丢（光影下主目标尺寸与 G-buffer 缩放并不一定相等，TAAU 时更是如此）。
    * 第一人称手部那一格仍走 {@link #stamp}，两套绑定方式按 {@code OutlineQueue#markRingDepth} 的时机选。
    */
   public static void stampIntoCurrentTarget(Runnable geometry) {
      geometry.run();
   }
}