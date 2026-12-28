package es.myfamilytube.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.widget.Toast;
import android.graphics.Typeface;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import es.myfamilytube.FamilyDiagnostics;
import es.myfamilytube.FamilyTexts;

/** Shows the diagnostics log so it can be photographed and sent. */
final class FamilyDiagnosticsDialog {
    private static final int LINES = 45;
    private static final int SEND_LINES = 500;

    private FamilyDiagnosticsDialog() {
    }

    static void show(Activity activity) {
        FamilyDiagnostics diagnostics = FamilyDiagnostics.instance(activity);
        StringBuilder text = new StringBuilder(diagnostics.deviceSummary()).append("\n\n");
        List<String> lines = diagnostics.lastLines(LINES);
        if (lines.isEmpty()) {
            text.append("Todavía no hay nada registrado.");
        }
        for (String line : lines) {
            text.append(line).append('\n');
        }

        float density = activity.getResources().getDisplayMetrics().density;
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextSize(11);
        view.setTextColor(0xFFF2F2F2);
        view.setTextIsSelectable(false);
        int pad = (int) (16 * density);
        view.setPadding(pad, pad, pad, pad);

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(0xFF101114);
        scroll.setFocusable(true);
        scroll.addView(view);
        // Scroll to the newest lines
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));

        AlertDialog shown = new AlertDialog.Builder(activity)
                .setTitle(FamilyTexts.t("Diagnóstico"))
                .setView(scroll)
                .setPositiveButton(FamilyTexts.t("Enviar"), (dialog, which) -> send(activity))
                .setNeutralButton(FamilyTexts.t("Borrar registro"), (dialog, which) -> diagnostics.clear())
                .setNegativeButton(FamilyTexts.t("Cerrar"), null)
                .show();

        // As wide as the screen, so the three buttons fit side by side
        if (shown.getWindow() != null) {
            shown.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    /** The whole log (not only what fits on screen) as text: by email, WhatsApp, Drive… */
    private static void send(Activity activity) {
        FamilyDiagnostics diagnostics = FamilyDiagnostics.instance(activity);
        StringBuilder text = new StringBuilder(diagnostics.deviceSummary()).append("\n\n");
        for (String line : diagnostics.lastLines(SEND_LINES)) {
            text.append(line).append('\n');
        }
        CharSequence app = activity.getApplicationInfo().loadLabel(activity.getPackageManager());
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, FamilyTexts.t("Diagnóstico de ") + app);
        intent.putExtra(Intent.EXTRA_TEXT, text.toString());
        try {
            activity.startActivity(Intent.createChooser(intent, FamilyTexts.t("Enviar el diagnóstico")));
        } catch (Exception e) {
            Toast.makeText(activity, FamilyTexts.t("No hay ninguna app para enviarlo (correo, WhatsApp…)"), Toast.LENGTH_LONG).show();
        }
    }

    /** After the app closed unexpectedly: say why and offer the details. */
    static void showProblem(Activity activity, String reason) {
        new AlertDialog.Builder(activity)
                .setTitle("La app se cerró sola")
                .setMessage("Motivo: " + reason + ".\n\nPuedes ver los detalles ahora o más tarde en Ajustes › Diagnóstico.")
                .setPositiveButton("Ver detalles", (dialog, which) -> show(activity))
                .setNegativeButton("Ahora no", null)
                .show();
    }
}
