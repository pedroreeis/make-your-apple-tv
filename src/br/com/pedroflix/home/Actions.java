package br.com.pedroflix.home;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.provider.Settings;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;

/**
 * Action registry shared by the Remote Studio (physical buttons), the Control Center and the
 * home grid. An action is a short string, so it can be stored, backed up and bound to a key.
 *
 *   app:<package>       open an installed app (TV activity first)
 *   input:<tv input id> switch to an HDMI/TV input
 *   settings:<name>     a system settings screen (wifi, bluetooth, display, sound, apps, all…)
 *   pedro:control       PedroTv Control Center
 *   pedro:home          PedroTv home
 *   pedro:assistant     the system assistant
 *   pedro:none          swallow the key (disable a button)
 *
 * To add a new feature reachable from buttons and menus: add one case to {@link #intent} and one
 * {@link Choice} in {@link #system}. Nothing else has to change.
 */
final class Actions {
    static final String NONE = "pedro:none", HOME = "pedro:home", ASSISTANT = "pedro:assistant";

    static final class Choice {
        final String action, label, detail; final int[] icon; final int color;
        Choice(String action, String label, String detail, int[] icon, int color) {
            this.action = action; this.label = label; this.detail = detail; this.icon = icon; this.color = color;
        }
    }

    static List<Choice> system() {
        List<Choice> list = new ArrayList<>();
        list.add(new Choice(KeyMap.CONTROL_CENTER, "Central de Controle", "Painel PedroTv", LineIcon.GEAR, TvDesign.GRAY));
        list.add(new Choice(HOME, "Início", "Tela inicial PedroTv", LineIcon.GRID, TvDesign.BLUE));
        list.add(new Choice(ASSISTANT, "Assistente", "Google Assistente", LineIcon.SPARK, TvDesign.INDIGO));
        list.add(new Choice("settings:wifi", "Wi‑Fi e rede", "Ajustes do sistema", LineIcon.NETWORK, TvDesign.BLUE));
        list.add(new Choice("settings:bluetooth", "Bluetooth", "Ajustes do sistema", LineIcon.BLUETOOTH, TvDesign.BLUE));
        list.add(new Choice("settings:display", "Imagem", "Ajustes do sistema", LineIcon.SCENE, TvDesign.ORANGE));
        list.add(new Choice("settings:sound", "Som", "Ajustes do sistema", LineIcon.SOUND, TvDesign.PINK));
        list.add(new Choice("settings:all", "Configurações da TV", "Ajustes do sistema", LineIcon.GEAR, TvDesign.GRAY));
        list.add(new Choice(NONE, "Desativar botão", "O botão não fará nada", LineIcon.HIDE, TvDesign.RED));
        return list;
    }

    static Intent intent(Context context, String action) {
        if (action == null) return null;
        if (action.startsWith("app:")) {
            String id = action.substring(4);
            PackageManager packages = context.getPackageManager();
            Intent launch = packages.getLeanbackLaunchIntentForPackage(id);
            if (launch == null) launch = packages.getLaunchIntentForPackage(id);
            return launch;
        }
        if (action.startsWith("input:"))
            return new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(action.substring(6)));
        switch (action) {
            case KeyMap.CONTROL_CENTER:
                return new Intent(context, MainActivity.class).putExtra(MainActivity.EXTRA_OPEN_QUICK_SETTINGS, true)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            case HOME:
                return new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            case ASSISTANT: return new Intent(Intent.ACTION_ASSIST);
            case "settings:wifi": return new Intent(Settings.ACTION_WIFI_SETTINGS);
            case "settings:bluetooth": return new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            case "settings:display": return new Intent(Settings.ACTION_DISPLAY_SETTINGS);
            case "settings:sound": return new Intent(Settings.ACTION_SOUND_SETTINGS);
            case "settings:apps": return new Intent(Settings.ACTION_APPLICATION_SETTINGS);
            case "settings:accessibility": return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            case "settings:storage": return new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
            case "settings:all": return new Intent(Settings.ACTION_SETTINGS);
            default: return null;
        }
    }

    /** Runs an action from any context (Activity or the key service). Returns false if unavailable. */
    static boolean run(Context context, String action) {
        if (NONE.equals(action)) return true;
        Intent intent = intent(context, action);
        if (intent == null) return false;
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (ActivityNotFoundException | SecurityException error) {
            Log.w("PedroTv", "Action unavailable " + action + ": " + error.getClass().getSimpleName());
            return false;
        }
    }

    static String label(Context context, String action) {
        if (action == null || action.isEmpty()) return "Comportamento original";
        for (Choice choice : system()) if (choice.action.equals(action)) return choice.label;
        if (action.startsWith("app:")) {
            try {
                PackageManager packages = context.getPackageManager();
                return packages.getApplicationLabel(packages.getApplicationInfo(action.substring(4), 0)).toString();
            } catch (PackageManager.NameNotFoundException missing) { return "App não instalado"; }
        }
        if (action.startsWith("input:")) {
            try {
                TvInputManager inputs = (TvInputManager) context.getSystemService(Context.TV_INPUT_SERVICE);
                if (inputs != null) for (TvInputInfo info : inputs.getTvInputList())
                    if (info.getId().equals(action.substring(6))) {
                        CharSequence custom = info.loadCustomLabel(context);
                        return String.valueOf(custom != null ? custom : info.loadLabel(context));
                    }
            } catch (RuntimeException ignored) { }
            return "Entrada da TV";
        }
        return action;
    }

    private Actions() { }
}
