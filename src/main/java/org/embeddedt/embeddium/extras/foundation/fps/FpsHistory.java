package org.embeddedt.embeddium.extras.foundation.fps;

import java.util.NoSuchElementException;

public class FpsHistory {
   private static final int LIMIT = 60;
   private final int[] samples = new int[LIMIT];
   private int next;
   private int size;
   private int sum;
   private int minimum = Integer.MAX_VALUE;
   private int minima;

   public void add(int fps) {
      if (size == LIMIT) {
         int expired = samples[next];
         sum -= expired;
         if (expired == minimum) minima--;
      } else {
         size++;
      }
      samples[next] = fps;
      sum += fps;
      if (++next == LIMIT) next = 0;
      if (fps <= minimum) {
         if (fps < minimum) minima = 0;
         minimum = fps;
         minima++;
      } else if (minima == 0) {
         minimum = Integer.MAX_VALUE;
         for (int value : samples) {
            if (value < minimum) {
               minimum = value;
               minima = 1;
            } else if (value == minimum) {
               minima++;
            }
         }
      }
   }

   public int getMinimum() {
      return size + 1 < LIMIT ? getAverage() : minimum;
   }

   public int getMaximum() {
      if (size == 0) throw new NoSuchElementException();
      int max = samples[0];
      for (int i = 1; i < size; i++) max = Math.max(max, samples[i]);
      return max;
   }

   public int getAverage() {
      return sum / size;
   }
}
