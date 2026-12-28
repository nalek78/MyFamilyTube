package es.myfamilytube.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.format.DateFormat;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import es.myfamilytube.profiles.FamilyBlockedLog;

/** For parents (behind the PIN): the videos a kid tried to open and were blocked. */
final class FamilyBlockedDialog {
    private FamilyBlockedDialog() {
    }

    static void show(Activity activity) {
        List<FamilyBlockedLog.Entry> entries = FamilyBlockedLog.list(activity);
        StringBuilder text = new StringBuilder();
        if (entries.isEmpty()) {
            text.append("Todavía no se ha bloqueado ningún vídeo.");
        }
        for (FamilyBlockedLog.Entry entry : entries) {
            text.append(entry.title.isEmpty() ? "Vídeo sin título (" + entry.videoId + ")" : entry.title).append('\n');
            if (!entry.author.isEmpty()) {
                text.append(entry.author).append('\n');
            }
            text.append(entry.kid).append(" · ").append(DateFormat.format("dd/MM HH:mm", entry.time))
                    .append(" · ").append(entry.reason).append("\n\n");
        }

        TextView view = new TextView(activity);
        view.setText(text.toString().trim());
        view.setTextSize(15);
        view.setTextColor(0xFFF2F2F2);
        int pad = (int) (16 * activity.getResources().getDisplayMetrics().density);
        view.setPadding(pad, pad, pad, pad);

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(0xFF101114);
        scroll.setFocusable(true);
        scroll.addView(view);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("Vídeos bloqueados")
                .setView(scroll)
                .setPositiveButton("Cerrar", null);
        if (!entries.isEmpty()) {
            builder.setNeutralButton("Borrar lista", (dialog, which) -> FamilyBlockedLog.clear(activity));
        }
        AlertDialog shown = builder.show();
        if (shown.getWindow() != null) {
            shown.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }
}
