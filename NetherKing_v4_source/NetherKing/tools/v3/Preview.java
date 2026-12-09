import dev.netherking.fx.GodModel;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;

public class Preview {
    static int color(byte k, int x, int y, int z) {
        int h = Math.floorMod(x * 7 + y * 13 + z * 5, 7);
        return switch (k) {
            case GodModel.BONE, GodModel.RIB -> h < 3 ? 0x6e675c : h < 5 ? 0x4f4a44 : h == 5 ? 0x8a8372 : 0x3b3835;
            case GodModel.ARM_R -> h < 3 ? 0x6e675c : h < 5 ? 0x4f4a44 : 0x8a8372;
            case GodModel.JOINT -> 0x23222a;
            case GodModel.TOOTH -> 0xcfc7ad;
            case GodModel.EYE -> 0xff1020;
            case GodModel.DARK -> 0x0a0a0c;
            case GodModel.HORN -> 0x2c2b34;
            case GodModel.CORE -> 0xff5a10;
            case GodModel.GHOST -> 0xa0303a;
            case GodModel.WISP -> 0x301418;
            case GodModel.FRAG -> 0x8a8372;
            default -> 0xff00ff;
        };
    }
    public static void main(String[] a) throws Exception {
        double scale = 0.8;
        GodModel g = new GodModel(scale);
        GodModel.Pose p = new GodModel.Pose();
        p.time = 40;
        Map<Long, Byte> cells = g.build(p);
        System.out.println("cells: " + cells.size() + " height " + g.fullHeightCells());
        render(cells, "/tmp/god_side.png", 90);
        render(cells, "/tmp/god_front.png", 0);
        render(cells, "/tmp/god_34.png", 40);
        // emergence stages
        for (double u : new double[]{0.2, 0.4, 0.62}) {
            GodModel.Pose q = new GodModel.Pose();
            q.u = u; q.reach = u > 0.6 ? 0.5 : 0; q.spread = 0.3; q.leftT = 0; q.ghost = 0; q.frags = 0; q.time = 10;
            render(g.build(q), "/tmp/god_u" + (int)(u*100) + ".png", 40);
        }
    }
    static void render(Map<Long, Byte> cells, String file, double yawDeg) throws Exception {
        int W = 900, Hh = 900;
        double yaw = Math.toRadians(yawDeg), cy = Math.cos(yaw), sy = Math.sin(yaw);
        double[] zb = new double[W * Hh]; Arrays.fill(zb, -1e9);
        BufferedImage img = new BufferedImage(W, Hh, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < W * Hh; i++) img.setRGB(i % W, i / W, 0x101018);
        double zoom = 9.5;
        for (Map.Entry<Long, Byte> en : cells.entrySet()) {
            int x = GodModel.kx(en.getKey()), y = GodModel.ky(en.getKey()), z = GodModel.kz(en.getKey());
            double rx = x * cy + z * sy, rz = -x * sy + z * cy;
            int col = color(en.getValue(), x, y, z);
            double shade = 0.75 + 0.25 * ((x * 3 + y * 5 + z * 7) % 3) / 2.0;
            int r = (int) (((col >> 16) & 255) * shade), gg = (int) (((col >> 8) & 255) * shade), b = (int) ((col & 255) * shade);
            int c2 = (Math.min(255, r) << 16) | (Math.min(255, gg) << 8) | Math.min(255, b);
            int px0 = (int) (W / 2 + rx * zoom - zoom / 2), py0 = (int) (Hh - 60 - y * zoom - zoom);
            for (int dx = 0; dx < zoom; dx++) for (int dy = 0; dy < zoom; dy++) {
                int px = px0 + dx, py = py0 + dy;
                if (px < 0 || py < 0 || px >= W || py >= Hh) continue;
                if (rz > zb[py * W + px]) { zb[py * W + px] = rz; img.setRGB(px, py, c2); }
            }
        }
        ImageIO.write(img, "png", new File(file));
    }
}
