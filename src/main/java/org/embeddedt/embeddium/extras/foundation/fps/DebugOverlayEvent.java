package org.embeddedt.embeddium.extras.foundation.fps;

import me.jellysquid.mods.sodium.client.render.FrameGeneration;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RenderGuiEvent.Pre;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import org.embeddedt.embeddium.extras.EmbyConfig;
import org.embeddedt.embeddium.extras.EmbyTools;
import org.embeddedt.embeddium.extras.SodiumExtras;
import org.embeddedt.embeddium.extras.foundation.fps.accessors.IUsageGPU;

@EventBusSubscriber(
   modid = "embeddium",
   bus = Bus.FORGE,
   value = {Dist.CLIENT}
)
public class DebugOverlayEvent {
   private static final FPSDisplay DISPLAY = new FPSDisplay();
   private static final Component MSG_FPS = Component.translatable("sodium.extras.options.displayfps.fps");
   private static final Component MSG_MIN = Component.translatable("sodium.extras.options.displayfps.min");
   private static final Component MSG_AVG = Component.translatable("sodium.extras.options.displayfps.avg");
   private static final Component MSG_GPU = Component.translatable("sodium.extras.options.displayfps.gpu");
   private static final Component MSG_MEM = Component.translatable("sodium.extras.options.displayfps.mem");
   private static final DebugOverlayEvent.AverageQueue AVERAGE = new DebugOverlayEvent.AverageQueue();
   private static int fps = -1;
   private static int minFPS = -1;
   private static int lastAvgFps = -1;
   private static int avgFPS = -1;
   private static int gpuPercent = -1;
   private static int memUsage = -1;

   @SubscribeEvent
   public static void onRenderOverlay(Pre event) {
      Minecraft minecraft = Minecraft.getInstance();
      int currentFps = minecraft.getFps();
      SodiumExtras.fpsHistory.add(currentFps);
      renderFPSChar(minecraft, event.getGuiGraphics());
   }

   /** F3: three rows under the game's own FPS line */
   @SubscribeEvent
   public static void onDebugText(CustomizeGuiOverlayEvent.DebugText event) {
      if (!Minecraft.getInstance().options.renderDebug || !FrameGeneration.active()) return;
      int total = FrameGeneration.shownPerSecond();
      int real = FrameGeneration.renderedPerSecond();
      var left = event.getLeft();
      // the first two rows are the version and the FPS
      int row = Math.min(2, left.size());
      left.add(row, Component.translatable("embeddium.options.frame_generation.debug.real", real).getString());
      left.add(row + 1, Component.translatable("embeddium.options.frame_generation.debug.generated", total - real).getString());
      left.add(row + 2, Component.translatable("embeddium.options.frame_generation.debug.total", total).getString());
   }

   public static void renderFPSChar(Minecraft mc, GuiGraphics graphics) {
      if (!mc.options.renderDebug && !mc.options.renderFpsChart) {
         Font font = mc.font;
         Integer scale = (Integer)mc.options.guiScale().get();
         EmbyConfig.FPSDisplayMode mode = (EmbyConfig.FPSDisplayMode)EmbyConfig.fpsDisplayMode.get();
         EmbyConfig.FPSDisplaySystemMode systemMode = (EmbyConfig.FPSDisplaySystemMode)EmbyConfig.fpsDisplaySystemMode.get();
         if (!mode.off() || !systemMode.off()) {
            DISPLAY.release();
            boolean generating = !mode.off() && FrameGeneration.active();
            if (generating) {
               // frame generation: these three take the place of the usual counters, which only see rendered frames
               int total = FrameGeneration.shownPerSecond();
               int real = FrameGeneration.renderedPerSecond();
               DISPLAY.append(ChatFormatting.AQUA)
                       .add(Component.translatable("embeddium.options.frame_generation.total", total))
                       .add(ChatFormatting.RESET);
               DISPLAY.append(EmbyTools.colorByLow(real))
                       .add(Component.translatable("embeddium.options.frame_generation.real", real))
                       .add(ChatFormatting.RESET);
               DISPLAY.append(ChatFormatting.GRAY)
                       .add(Component.translatable("embeddium.options.frame_generation.generated", total - real))
                       .add(ChatFormatting.RESET);
            } else switch (mode) {
               case SIMPLE:
                  DISPLAY.append(calculateFPS$getColor(mc)).add(fix(fps)).add(" ").add(MSG_FPS.getString()).add(ChatFormatting.RESET);
                  break;
               case ADVANCED:
                  DISPLAY.append(calculateFPS$getColor(mc)).add(fix(fps)).add(ChatFormatting.RESET);
                  DISPLAY.append(calculateMinFPS$getColor(mc)).add(MSG_MIN).add(" ").add(fix(minFPS)).add(ChatFormatting.RESET);
                  DISPLAY.append(calculateAvgFPS$getColor(mc)).add(MSG_AVG).add(" ").add(fix(avgFPS)).add(ChatFormatting.RESET);
            }

            if (!DISPLAY.isEmpty()) {
               DISPLAY.split();
            }

            switch (systemMode) {
               case GPU:
                  DISPLAY.append(calculateGPUPercent$getColor(mc)).add(MSG_GPU).add(" ").add(fix(gpuPercent)).add("%").add(ChatFormatting.RESET);
                  break;
               case RAM:
                  DISPLAY.append(calculateMemPercent$getColor()).add(MSG_MEM).add(" ").add(fix(memUsage)).add("%").add(ChatFormatting.RESET);
                  break;
               case ON:
                  DISPLAY.append(calculateGPUPercent$getColor(mc)).add(MSG_GPU).add(" ").add(fix(gpuPercent)).add("%").add(ChatFormatting.RESET);
                  DISPLAY.append(calculateMemPercent$getColor()).add(MSG_MEM).add(" ").add(fix(memUsage)).add("%").add(ChatFormatting.RESET);
            }

            if (DISPLAY.isEmpty()) {
               DISPLAY.add("FATAL ERROR");
            }

            float margin = scale > 0 ? (float)EmbyConfig.fpsDisplayMarginCache / scale.intValue() : EmbyConfig.fpsDisplayMarginCache;
            String displayString = DISPLAY.toString();
            var gravity = EmbyConfig.fpsDisplayGravity.get();
            int width = gravity == EmbyConfig.FPSDisplayGravity.LEFT && !EmbyConfig.fpsDisplayShadowCache
                    ? 0 : font.width(displayString);
            float maxPosX = graphics.guiWidth() - width;

            float posX = switch (gravity) {
               case LEFT -> margin;
               case CENTER -> maxPosX / 2.0F;
               case RIGHT -> maxPosX - margin;
            };
            graphics.pose().pushPose();
            if (EmbyConfig.fpsDisplayShadowCache) {
               graphics.fill((int)posX - 2, (int)margin - 2, (int)posX + width + 2, (int)(margin + 9.0F) + 1, -1873784752);
               graphics.flush();
            }

            graphics.drawString(font, displayString, (int)posX, (int)margin, -1, true);
            DISPLAY.release();
            graphics.pose().popPose();
         }
      }
   }

   private static ChatFormatting calculateFPS$getColor(Minecraft mc) {
      fps = mc.getFps();
      return EmbyTools.colorByLow(fps);
   }

   private static ChatFormatting calculateMinFPS$getColor(Minecraft mc) {
      FpsHistory history = SodiumExtras.fpsHistory;
      int min = history.getMinimum();
      minFPS = min;
      return EmbyTools.colorByLow(minFPS);
   }

   private static ChatFormatting calculateAvgFPS$getColor(Minecraft mc) {
      if (mc.getFps() != lastAvgFps) {
         AVERAGE.push(lastAvgFps = mc.getFps());
         avgFPS = AVERAGE.calculate();
      }

      return EmbyTools.colorByLow(avgFPS);
   }

   private static ChatFormatting calculateGPUPercent$getColor(Minecraft mc) {
      int value = (int)((IUsageGPU)mc).embPlus$getSyncGpu();
      gpuPercent = value > 0 ? Math.min(value, 100) : -1;
      return EmbyTools.colorByPercent(gpuPercent);
   }

   private static ChatFormatting calculateMemPercent$getColor() {
      memUsage = (int)(EmbyTools.ramUsed() * 100L / Runtime.getRuntime().maxMemory());
      return EmbyTools.colorByPercent(memUsage);
   }

   private static String fix(int value) {
      return value == -1 ? "--" : value + "";
   }

   public static class AverageQueue {
      private final int[] QUEUE = new int[14];
      private int used = 0;

      void push(int value) {
         if (this.used == this.QUEUE.length) {
            this.used = 0;
         }

         this.QUEUE[this.used] = value;
         this.used++;
      }

      int calculate() {
         int times = 0;

         for (int i = 0; i < this.used; i++) {
            times += this.QUEUE[i];
         }

         return times / this.used;
      }
   }
}
