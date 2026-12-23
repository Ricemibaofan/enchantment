package com.outline.client.config.widget;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** 通用滑杆：把 {@code [minValue, maxValue]} 的实数映射到滑杆 0~1 位置，文本与副作用都由调用方注入。 */
public final class Slider extends AbstractSliderButton {
   private final double minValue;
   private final double maxValue;
   private final DoubleFunction<String> formatter;
   private final DoubleConsumer apply;

   public Slider(int x, int y, int w, int h, double minValue, double maxValue, double initial,
                 DoubleFunction<String> formatter, DoubleConsumer apply) {
      super(x, y, w, h, Component.empty(), (Mth.clamp(initial, minValue, maxValue) - minValue) / (maxValue - minValue));
      this.minValue = minValue;
      this.maxValue = maxValue;
      this.formatter = formatter;
      this.apply = apply;
      this.updateMessage();
   }

   /** 当前值。 */
   public double number() {
      return this.minValue + this.value * (this.maxValue - this.minValue);
   }

   /** 恢复到指定值（行内重置按钮调用）并立即生效。 */
   public void setNumber(double number) {
      this.value = (Mth.clamp(number, this.minValue, this.maxValue) - this.minValue) / (this.maxValue - this.minValue);
      this.updateMessage();
      this.applyValue();
   }

   @Override
   protected void updateMessage() {
      this.setMessage(Component.literal(this.formatter.apply(this.number())));
   }

   @Override
   protected void applyValue() {
      this.apply.accept(this.number());
   }
}
