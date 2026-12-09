package dev.netherking.shard;

import dev.netherking.fx.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;

public class PlanTest {
    public static void main(String[] a) throws Exception {
        long t0 = System.nanoTime();
        MountainPlan p = new MountainPlan(42, 0, 0, 50, 11, 0.92, 30, 62, 11, 19);
        System.out.printf("plan %d ms, size %d, columns %d, peaks %d%n", (System.nanoTime() - t0) / 1_000_000, p.size, p.columns(), p.peaks.size());
        long blocks = 0; int max = 0;
        for (int h : p.height) { blocks += h; max = Math.max(max, h); }
        System.out.println("approx blocks " + blocks + " max height " + max);
        BufferedImage img = new BufferedImage(p.size * 5, p.size * 5, BufferedImage.TYPE_INT_RGB);
        for (int z = 0; z < p.size; z++) for (int x = 0; x < p.size; x++) {
            int h = p.height[z * p.size + x];
            int v = h == 0 ? 0 : Math.min(255, 40 + h * 4);
            int c = h == 0 ? 0x101010 : (v << 16) | ((v / 4) << 8);
            for (int i = 0; i < 5; i++) for (int j = 0; j < 5; j++) img.setRGB(x * 5 + i, z * 5 + j, c);
        }
        ImageIO.write(img, "png", new File("/tmp/mountains.png"));
        // side silhouette along z=0 slice through a peak
        Map<Integer,Integer> mats = new TreeMap<>();
        for (int i = 0; i < 20000; i++) {
            int m = p.material(i % 97, 10 + i % 31, i % 53, 40, 0);
            mats.merge(m, 1, Integer::sum);
        }
        System.out.println("materials " + mats);
        MeteorModel m = new MeteorModel(7, 3.5);
        System.out.println("meteor cells r3.5: " + m.cells().size() + "  r2: " + new MeteorModel(3, 2).cells().size() + "  r5: " + new MeteorModel(3, 5).cells().size());
        Random r = new Random(1);
        double sum = 0; int n = 100000; double mn = 99, mx = 0;
        for (int i = 0; i < n; i++) { double pw = ExplosionMath.rollMinecartPower(r); sum += pw; mn = Math.min(mn, pw); mx = Math.max(mx, pw); }
        System.out.printf("power mean %.3f min %.3f max %.3f%n", sum / n, mn, mx);
        for (double d : new double[]{0, 2, 4, 6, 8, 10, 12, 16}) System.out.printf("dist %.0f: p4=%.0f p6.25=%.0f p8.5=%.0f%n", d, ExplosionMath.rawDamage(4, d, 1), ExplosionMath.rawDamage(6.25, d, 1), ExplosionMath.rawDamage(8.5, d, 1));
    }
}
