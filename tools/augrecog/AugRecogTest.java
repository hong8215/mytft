package com.freeworld.tft;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PC 에서 증강 인식(AugRecognizer)을 시험하는 도구. 앱과 같은 인식 코드를 그대로 씀.
 *
 * 빌드·실행 (저장소 폴더에서, JDK 17):
 *   javac -encoding UTF-8 -d build\augrecog tools\augrecog\AugRecogTest.java app\src\main\java\com\freeworld\tft\AugRecognizer.java
 *   java -cp build\augrecog com.freeworld.tft.AugRecogTest 캡처.png [--out 표시.png] [--dx 0.42] [--cy 0.40] [--size 0.12] [--sx 0.08] [--sy 0.10]
 *   java -cp build\augrecog com.freeworld.tft.AugRecogTest --selftest      (캡처 없이: 가짜 화면을 만들어 맞히는지 확인)
 *
 *  - 증강 아이콘(app/src/main/assets/icons/a/*.webp)은 ffmpeg 로 png 로 바꿔 build\augrecog\icons 에 한 번만 만들어 둠
 *  - 증강 이름·등급은 app/src/main/assets/data.json 에서 읽음 (없으면 파일 이름만)
 *  - --out: 찾은 아이콘 자리(초록=확실, 노랑=「?」)와 추정 자리(파랑 점선 범위)를 그린 그림 → 비율 상수를 맞출 때 봄
 *  - 휴대폰에서 「화면에서 인식」을 누르면 마지막 캡처가 Android/data/com.hongsj.mytft/files/aug_capture.png 에 남음
 *    (adb pull /sdcard/Android/data/com.hongsj.mytft/files/aug_capture.png)
 */
public class AugRecogTest {
    static final String ICON_SRC = "app/src/main/assets/icons/a";
    static final String ICON_PNG = "build/augrecog/icons";
    static final Map<String, String[]> info = new HashMap<>(); // 소문자 api → {이름, 등급}
    static boolean noBg = false;

    public static void main(String[] a) throws Exception {
        String cap = null, out = null;
        boolean self = false;
        for (int i = 0; i < a.length; i++) {
            switch (a[i]) {
                case "--out": out = a[++i]; break;
                case "--dx": AugRecognizer.CARD_DX = Float.parseFloat(a[++i]); break;
                case "--cy": AugRecognizer.ICON_CY = Float.parseFloat(a[++i]); break;
                case "--size": AugRecognizer.ICON_SIZE = Float.parseFloat(a[++i]); break;
                case "--sx": AugRecognizer.SEARCH_X = Float.parseFloat(a[++i]); break;
                case "--sy": AugRecognizer.SEARCH_Y = Float.parseFloat(a[++i]); break;
                case "--selftest": self = true; break;
                case "--nobg": noBg = true; break;          // 가짜 화면: 아이콘의 검은 바탕을 빼고 무늬 있는 카드 위에
                default: cap = a[i];
            }
        }
        if (cap == null && !self) { System.out.println("사용법: AugRecogTest 캡처.png [--out 표시.png] [--dx --cy --size --sx --sy] | --selftest"); return; }
        readInfo();
        Map<String, BufferedImage> icons = loadIcons();
        AugRecognizer r = new AugRecognizer();
        for (Map.Entry<String, BufferedImage> e : icons.entrySet()) {
            BufferedImage b = e.getValue();
            String[] in = info.get(e.getKey());
            r.add(e.getKey(), in == null ? "?" : in[1], argb(b), b.getWidth(), b.getHeight());
        }
        System.out.println("아이콘 " + r.size() + "개");
        if (self) { selfTest(r, icons, out); return; }
        BufferedImage img = ImageIO.read(new File(cap));
        if (img == null) throw new IllegalArgumentException("그림을 읽지 못함: " + cap);
        run(r, img, out);
    }

    static AugRecognizer.Hit[] run(AugRecognizer r, BufferedImage img, String out) throws Exception {
        long t0 = System.nanoTime();
        AugRecognizer.Hit[] hs = r.find(argb(img), img.getWidth(), img.getHeight(), null);
        System.out.printf(Locale.ROOT, "화면 %dx%d · %.0f ms%n", img.getWidth(), img.getHeight(), (System.nanoTime() - t0) / 1e6);
        for (int i = 0; i < 3; i++) {
            AugRecognizer.Hit h = hs[i];
            System.out.printf(Locale.ROOT, "  %d번 카드: %s %s (%s) 점수 %.3f · 2등 %s %.3f · 자리 x=%d y=%d 크기=%d%n", i + 1,
                    h.low ? "?" : "✓", name(h.api), h.rarity, h.score, name(h.secondApi), h.second, h.x, h.y, h.size);
        }
        if (out != null) {
            BufferedImage o = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = o.createGraphics();
            g.drawImage(img, 0, 0, null);
            int H = img.getHeight();
            g.setStroke(new BasicStroke(2, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{8, 6}, 0));
            g.setColor(new Color(0x5B9BFF));
            for (int k = 0; k < 3; k++) {
                float cx = img.getWidth() / 2f + (k - 1) * AugRecognizer.CARD_DX * H, cy = AugRecognizer.ICON_CY * H, s = AugRecognizer.ICON_SIZE * H;
                float rx = AugRecognizer.SEARCH_X * H + s / 2, ry = AugRecognizer.SEARCH_Y * H + s / 2;
                g.drawRect(Math.round(cx - rx), Math.round(cy - ry), Math.round(2 * rx), Math.round(2 * ry));
            }
            g.setStroke(new BasicStroke(3));
            for (AugRecognizer.Hit h : hs) {
                g.setColor(h.low ? Color.YELLOW : Color.GREEN);
                g.drawRect(h.x, h.y, h.size, h.size);
            }
            g.dispose();
            ImageIO.write(o, "png", new File(out));
            System.out.println("표시 그림: " + new File(out).getAbsolutePath());
        }
        return hs;
    }

    /** 캡처 없이 확인: 어두운 바탕에 아이콘 3개를 등급 색으로 칠하고 크기·위치를 조금 틀어 놓은 뒤 맞히는지 */
    static void selfTest(AugRecognizer r, Map<String, BufferedImage> icons, String out) throws Exception {
        Random rnd = new Random(7);
        String[] keys = icons.keySet().toArray(new String[0]);
        java.util.Arrays.sort(keys);
        int ok = 0, total = 0, lowRight = 0, sameIcon = 0, wrongSure = 0;
        for (int round = 0; round < 20; round++) {
            int W = rnd.nextBoolean() ? 2400 : 1920, H = 1080;
            BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(new Color(20 + rnd.nextInt(30), 25 + rnd.nextInt(30), 40 + rnd.nextInt(30)));
            g.fillRect(0, 0, W, H);
            String[] pick = new String[3];
            // 실제처럼 세 장은 같은 등급
            String[] rars = {"silver", "gold", "prismatic"};
            String rar = rars[rnd.nextInt(3)];
            java.util.List<String> pool = new java.util.ArrayList<>();
            for (String k2 : keys) { String[] in = info.get(k2); if (in != null && rar.equals(in[1])) pool.add(k2); }
            if (pool.size() < 3) pool = java.util.Arrays.asList(keys);
            int ti = java.util.Arrays.asList(rars).indexOf(rar);
            for (int k = 0; k < 3; k++) {
                pick[k] = pool.get(rnd.nextInt(pool.size()));
                float s = AugRecognizer.ICON_SIZE * H * (0.85f + rnd.nextFloat() * 0.35f);
                float cx = W / 2f + (k - 1) * AugRecognizer.CARD_DX * H + (rnd.nextFloat() - 0.5f) * 0.08f * H;
                float cy = AugRecognizer.ICON_CY * H + (rnd.nextFloat() - 0.5f) * 0.10f * H;
                g.setPaint(new java.awt.GradientPaint(cx - 0.17f * H, cy - 0.2f * H, new Color(70, 60, 110), cx + 0.17f * H, cy + 0.4f * H, new Color(25, 35, 55)));
                g.fillRoundRect(Math.round(cx - 0.17f * H), Math.round(cy - 0.2f * H), Math.round(0.34f * H), Math.round(0.6f * H), 20, 20);
                BufferedImage ic = tint(icons.get(pick[k]), ti);
                g.drawImage(ic, Math.round(cx - s / 2), Math.round(cy - s / 2), Math.round(s), Math.round(s), null);
            }
            g.dispose();
            // 잡음
            for (int i = 0; i < W * H / 20; i++) { int x = rnd.nextInt(W), y = rnd.nextInt(H); img.setRGB(x, y, img.getRGB(x, y) ^ 0x101010); }
            System.out.println("— 가짜 화면 " + (round + 1) + ": 정답 " + name(pick[0]) + " / " + name(pick[1]) + " / " + name(pick[2]));
            AugRecognizer.Hit[] hs = run(r, img, round == 0 ? out : null);
            for (int k = 0; k < 3; k++) {
                total++;
                boolean right = pick[k].equals(hs[k].api);
                if (right) ok++;
                if (right && hs[k].low) lowRight++;
                if (!right && !hs[k].low) wrongSure++;
                // 틀렸지만 고른 것이 정답과 아이콘이 똑같은 경우 (아이콘만으로는 구분 불가)
                if (!right && hs[k].api != null && same(icons.get(pick[k]), icons.get(hs[k].api))) sameIcon++;
            }
        }
        System.out.printf("맞힘 %d/%d (그중 「?」로 표시된 것 %d) · 틀린 것 중 아이콘이 정답과 똑같은 것 %d · 틀렸는데 확실(✓)로 표시 %d%n", ok, total, lowRight, sameIcon, wrongSure);
    }

    static boolean same(BufferedImage a, BufferedImage b) {
        if (a == null || b == null || a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;
        long diff = 0;
        for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) diff += Math.abs(AugRecognizer.luma(a.getRGB(x, y)) - AugRecognizer.luma(b.getRGB(x, y)));
        return diff / (double) (a.getWidth() * a.getHeight()) < 3;
    }

    /** 앱처럼 등급 색으로 다시 칠함 (밝기 → 어두운 색~밝은 색) */
    static BufferedImage tint(BufferedImage b, int k) {
        int[][] pal = {{0x1B3354, 0xE4F0FF}, {0x3D2E05, 0xFFD27A}, {0x4A2BB0, 0xFFE6FF}};
        int dk = pal[k % 3][0], lt = pal[k % 3][1];
        BufferedImage o = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < b.getHeight(); y++) for (int x = 0; x < b.getWidth(); x++) {
            int c = b.getRGB(x, y), al = c >>> 24;
            float l = Math.min(1f, AugRecognizer.luma(c) / 255f * 1.6f);
            int rr = (int) (((dk >> 16) & 255) + (((lt >> 16) & 255) - ((dk >> 16) & 255)) * l);
            int gg = (int) (((dk >> 8) & 255) + (((lt >> 8) & 255) - ((dk >> 8) & 255)) * l);
            int bb = (int) ((dk & 255) + ((lt & 255) - (dk & 255)) * l);
            if (noBg) al = (int) Math.max(0, Math.min(255, (AugRecognizer.luma(c) - 14) / 26f * 255));
            o.setRGB(x, y, (al << 24) | (rr << 16) | (gg << 8) | bb);
        }
        return o;
    }

    static String name(String api) {
        if (api == null) return "-";
        String[] in = info.get(api);
        return in == null ? api : in[0];
    }

    static int[] argb(BufferedImage b) { return b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth()); }

    static void readInfo() {
        try {
            String s = new String(Files.readAllBytes(new File("app/src/main/assets/data.json").toPath()), StandardCharsets.UTF_8);
            int at = s.indexOf("\"augs\":{");
            if (at < 0) return;
            Matcher m = Pattern.compile("\"([^\"]+)\":\\{\"n\":\"((?:[^\"\\\\]|\\\\.)*)\"[^{}]*?\"r\":\"(\\w*)\"").matcher(s);
            m.region(at, s.length());
            while (m.find()) info.putIfAbsent(m.group(1).toLowerCase(Locale.ROOT), new String[]{m.group(2), m.group(3)});
        } catch (Exception ignored) {}
    }

    /** webp 아이콘 → png (ffmpeg, 한 번만) → 읽기 */
    static Map<String, BufferedImage> loadIcons() throws Exception {
        File src = new File(ICON_SRC), dst = new File(ICON_PNG);
        dst.mkdirs();
        Map<String, BufferedImage> m = new HashMap<>();
        File[] fs = src.listFiles((d, n) -> n.endsWith(".webp"));
        if (fs == null) throw new IllegalStateException("아이콘 폴더가 없음: " + src.getAbsolutePath());
        for (File f : fs) {
            String api = f.getName().substring(0, f.getName().length() - 5);
            if (api.contains("heroaugment")) continue;
            File png = new File(dst, api + ".png");
            if (!png.exists()) {
                Process p = new ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", f.getPath(), png.getPath()).redirectErrorStream(true).start();
                p.getInputStream().readAllBytes();
                p.waitFor();
            }
            BufferedImage b = png.exists() ? ImageIO.read(png) : null;
            if (b != null) m.put(api, b);
        }
        return m;
    }
}
