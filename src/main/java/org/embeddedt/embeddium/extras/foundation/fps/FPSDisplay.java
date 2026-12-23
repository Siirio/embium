package org.embeddedt.embeddium.extras.foundation.fps;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

public class FPSDisplay {
   private final StringBuilder builder = new StringBuilder(64);
   private boolean split = false;
   private boolean divisor = false;

   public FPSDisplay append(String param) {
      if (this.split) {
         this.builder.append(" - ");
      }

      if (this.divisor) {
         this.builder.append(" | ");
      }

      this.builder.append(param);
      this.split = false;
      this.divisor = true;
      return this;
   }

   public FPSDisplay append(Component component) {
      return this.append(component.getString());
   }

   public FPSDisplay append(ChatFormatting formatting) {
      return this.append(formatting.toString());
   }

   public FPSDisplay add(int param) {
      this.builder.append(param);
      return this;
   }

   public FPSDisplay add(String param) {
      this.builder.append(param);
      return this;
   }

   public FPSDisplay add(Component component) {
      return this.add(component.getString());
   }

   public FPSDisplay add(ChatFormatting formatting) {
      return this.add(formatting.toString());
   }

   public void split() {
      this.split = true;
      this.divisor = false;
   }

   public boolean isEmpty() {
      return this.builder.isEmpty();
   }

   public void release() {
      this.builder.setLength(0);
      this.split = false;
      this.divisor = false;
   }

   @Override
   public String toString() {
      return this.builder.toString();
   }
}
