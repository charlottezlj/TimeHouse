package com.restartday.fitness.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.AnimationDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** A read-only gallery. Candidate frames are never exercise media or review records. */
final class MotionCandidates {
    private static final String ROOT = "motion_candidates/";
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    static void show(Activity activity) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                activity.getAssets().open(ROOT + "index.json"), StandardCharsets.UTF_8))) {
            StringBuilder json = new StringBuilder();
            for (String line; (line = in.readLine()) != null;) json.append(line);
            JSONArray items = new JSONArray(json.toString());
            String[] names = new String[items.length()];
            for (int i = 0; i < names.length; i++) names[i] = items.getJSONObject(i).getString("name");
            // Keep the list open underneath the preview so returning doesn't lose the user's place.
            new AlertDialog.Builder(activity)
                    .setTitle("候选示范 · 仅供对照")
                    .setSingleChoiceItems(names, -1, (d, index) -> {
                        try {
                            preview(activity, items.getJSONObject(index));
                        } catch (IOException | JSONException e) {
                            unavailable(activity);
                        }
                    })
                    .setNegativeButton("关闭", null)
                    .show();
        } catch (IOException | JSONException e) {
            unavailable(activity);
        }
    }

    private static void unavailable(Activity activity) {
        Toast.makeText(activity, "候选示范暂不可用", Toast.LENGTH_SHORT).show();
    }

    private static void preview(Activity a, JSONObject item) throws IOException, JSONException {
        String name = item.getString("name");
        JSONArray frames = item.getJSONArray("frames");
        Drawable[] images = new Drawable[frames.length()];
        if (images.length != 3 && images.length != 1) throw new IOException("Unexpected frame count");
        for (int i = 0; i < images.length; i++) {
            String file = frames.getJSONObject(i).getString("file");
            try (InputStream in = a.getAssets().open(ROOT + file)) {
                images[i] = Drawable.createFromStream(in, file);
                if (images[i] == null) throw new IOException("Invalid preview");
            }
        }

        ScrollView scroll = new ScrollView(a);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(a, 16);
        content.setPadding(pad, dp(a, 8), pad, pad);
        scroll.addView(content);
        content.addView(label(a, "未复核 · 不用于跟练或推荐"));
        ImageView image = new ImageView(a);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(images.length == 1 ? Color.WHITE : 0xff163d3b);
        image.setImageDrawable(images[0]);
        image.setContentDescription(name + (images.length == 1 ? " · 两个姿势" : " · 第 1 帧"));
        content.addView(image, ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 206));

        AnimationDrawable loop = new AnimationDrawable();
        if (images.length == 3) {
            // Static source poses, no interpolation. Clone drawables to keep their callbacks separate.
            for (int i : new int[]{0, 1, 2, 1}) {
                Drawable.ConstantState state = images[i].getConstantState();
                if (state == null) throw new IOException("Cannot clone preview");
                loop.addFrame(state.newDrawable(a.getResources()), 580);
            }
            loop.setOneShot(false);
            LinearLayout steps = new LinearLayout(a);
            Button play = button(a, "循环试播");
            for (int i = 0; i < images.length; i++) {
                final int index = i;
                Button step = button(a, (i + 1) + " 帧");
                step.setContentDescription("查看第 " + (i + 1) + " 帧");
                step.setOnClickListener(v -> {
                    loop.stop();
                    image.setImageDrawable(images[index]);
                    image.setContentDescription(name + " · 第 " + (index + 1) + " 帧");
                    play.setText("循环试播");
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
                lp.setMargins(i == 0 ? 0 : dp(a, 8), dp(a, 8), 0, dp(a, 8));
                steps.addView(step, lp);
            }
            content.addView(steps);
            play.setOnClickListener(v -> {
                if (loop.isRunning()) {
                    loop.stop();
                    image.setImageDrawable(loop.getCurrent());
                    image.setContentDescription(name + " · 已暂停");
                    play.setText("循环试播");
                } else {
                    image.setImageDrawable(loop);
                    loop.start();
                    image.setContentDescription(name + " · 试播中");
                    play.setText("暂停试播");
                }
            });
            content.addView(play);
        }
        content.addView(label(a, item.getString("note")));
        String provider = item.getString("provider");
        String credit = "Workout Guide".equals(provider) ? "Workout Guide © 2026 Bryl Lim · SVG 转 PNG，倒序展示"
                : "Flow".equals(provider) ? "Flow · AI 剪影 · SVG 转 PNG，来源记录不完整"
                : "wger · Kettlebell deadlifts · AI 图，原图未改";
        content.addView(label(a, credit));
        String first = frames.getJSONObject(0).getString("source");
        String source = images.length == 1 ? first : first.substring(0, first.lastIndexOf('/'))
                .replace("raw.githubusercontent.com/ozansozuozgit/flow-exercise-dataset/",
                        "github.com/ozansozuozgit/flow-exercise-dataset/tree/")
                .replace("raw.githubusercontent.com/bryllim/workout-guide/",
                        "github.com/bryllim/workout-guide/tree/");
        link(a, content, "查看原始素材", source);
        boolean cc0 = "Flow".equals(provider);
        link(a, content, item.getString("license"), cc0 ? "https://creativecommons.org/publicdomain/zero/1.0/"
                : "https://creativecommons.org/licenses/by-sa/4.0/");
        if (cc0) link(a, content, "查看来源限制", "https://github.com/ozansozuozgit/flow-exercise-dataset/blob/"
                + "961bb2739015da373daa43b960c28ee839fe93e6/NOTICE.md");
        new AlertDialog.Builder(a).setTitle(name).setView(scroll).setNegativeButton("返回", null)
                .setOnDismissListener(dialog -> loop.stop()).show();
    }

    private static int dp(Activity a, int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }

    private static TextView label(Activity a, String text) {
        TextView label = new TextView(a);
        label.setTextSize(14);
        label.setTextColor(0xff26483c);
        label.setText(text);
        label.setPadding(0, dp(a, 8), 0, dp(a, 8));
        return label;
    }

    private static Button button(Activity a, String name) {
        Button b = new Button(a);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(a, 48));
        b.setText(name);
        b.setTextSize(14);
        b.setPadding(dp(a, 6), dp(a, 8), dp(a, 6), dp(a, 8));
        return b;
    }

    private static void link(Activity a, LinearLayout content, String name, String url) {
        Button open = button(a, name);
        open.setOnClickListener(v -> {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(a, "未找到浏览器", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, WRAP);
        lp.topMargin = dp(a, 8);
        content.addView(open, lp);
    }
}
