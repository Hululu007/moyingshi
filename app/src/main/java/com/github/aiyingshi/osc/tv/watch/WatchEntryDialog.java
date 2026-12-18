package com.github.aiyingshi.osc.tv.watch;

import android.app.Activity;
import android.net.Uri;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.github.aiyingshi.osc.tv.R;
import com.github.aiyingshi.osc.tv.setting.Setting;
import com.github.aiyingshi.osc.tv.utils.Notify;

/**
 * 一起看入口弹窗：昵称 + 建房（带播放页参数）/ 填房号进房。
 * TV 端只进房（params 为 null）。隐私局限在弹窗里明示。
 */
public final class WatchEntryDialog {

    private WatchEntryDialog() {
    }

    public static void show(Activity activity, @Nullable WatchRoomActivity.CreateParams params) {
        int padding = (int) (20 * activity.getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(padding, padding / 2, padding, 0);

        EditText nickname = field(activity, R.string.watch_nickname_hint, InputType.TYPE_CLASS_TEXT);
        nickname.setText(Setting.getWatchNickname());
        root.addView(label(activity, R.string.watch_nickname));
        root.addView(nickname);

        EditText password = field(activity, params != null ? R.string.watch_password_hint : R.string.watch_password_join_hint,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(password);

        EditText roomCode = field(activity, R.string.watch_room_code_hint, InputType.TYPE_CLASS_NUMBER);
        root.addView(roomCode);

        TextView privacy = new TextView(activity);
        privacy.setText(R.string.watch_privacy);
        privacy.setTextSize(12);
        privacy.setPadding(0, padding / 2, 0, 0);
        root.addView(privacy);

        EditText codeField = roomCode;
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(R.string.watch_title)
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.watch_join, (dialog, which) -> {
                    String code = codeField.getText() == null ? "" : codeField.getText().toString().trim();
                    if (code.length() != 6) {
                        Notify.show(R.string.watch_need_code);
                        return;
                    }
                    String name = saveNickname(nickname);
                    WatchRoomActivity.startGuest(activity, code, name, textOf(password));
                });
        if (params != null) {
            builder.setPositiveButton(R.string.watch_create, (dialog, which) -> {
                String name = saveNickname(nickname);
                String pwd = textOf(password);
                if (isLocalUrl(params.url)) {
                    new AlertDialog.Builder(activity)
                            .setTitle(R.string.watch_local_url_title)
                            .setMessage(R.string.watch_local_url_msg)
                            .setPositiveButton(R.string.watch_create, (d, w) ->
                                    WatchRoomActivity.startHost(activity, WatchSession.newRoomCode(), name, pwd, params))
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                } else {
                    WatchRoomActivity.startHost(activity, WatchSession.newRoomCode(), name, pwd, params);
                }
            });
        }
        builder.show();
    }

    /** 本地代理/内网地址：朋友的手机多半连不上，建房前提示。 */
    static boolean isLocalUrl(String url) {
        if (TextUtils.isEmpty(url)) return false;
        try {
            String host = Uri.parse(url).getHost();
            if (TextUtils.isEmpty(host)) return false;
            host = host.toLowerCase();
            if (host.equals("localhost") || host.equals("127.0.0.1") || host.startsWith("192.168.")
                    || host.startsWith("10.") || host.endsWith(".local")) return true;
            if (host.startsWith("172.")) {
                String[] parts = host.split("\\.");
                if (parts.length == 4) {
                    int second = Integer.parseInt(parts[1]);
                    return second >= 16 && second <= 31;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static String saveNickname(EditText field) {
        String name = textOf(field);
        Setting.putWatchNickname(name);
        return name;
    }

    private static String textOf(EditText field) {
        return field.getText() == null ? "" : field.getText().toString().trim();
    }

    private static TextView label(Activity activity, int resId) {
        TextView view = new TextView(activity);
        view.setText(resId);
        view.setTextSize(13);
        return view;
    }

    private static EditText field(Activity activity, int hintRes, int inputType) {
        EditText edit = new EditText(activity);
        edit.setHint(hintRes);
        edit.setInputType(inputType);
        edit.setSingleLine(true);
        edit.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return edit;
    }
}
