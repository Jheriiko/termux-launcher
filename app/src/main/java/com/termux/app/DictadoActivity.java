package com.termux.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

/** Abre el reconocimiento de voz del telefono y deja el texto en el Teclado Dev. */
public class DictadoActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) return;
        if (getIntent().getBooleanExtra("permiso", false)) {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 5);
            } else {
                finish();
            }
            return;
        }
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, getIntent().getBooleanExtra("ia", false) ? "Dile a la IA qué hacer" : "Habla ahora");
            startActivityForResult(i, 77);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Este teléfono no tiene reconocimiento de voz", Toast.LENGTH_LONG).show();
            finish();
        } catch (Exception e) {
            finish();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        finish();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 77 && res == RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) {
                if (getIntent().getBooleanExtra("ia", false)) {
                    try {
                        Intent ai = new Intent(this, AiActivity.class);
                        ai.putExtra("tarea", r.get(0));
                        ai.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(ai);
                    } catch (Exception e) {
                        Toast.makeText(this, "No se pudo abrir el asistente", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    DevKeyboardService.pendingDictado = r.get(0);
                    DevKeyboardService.deliverDictado();
                }
            }
        }
        finish();
    }
}
