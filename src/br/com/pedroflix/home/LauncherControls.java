package br.com.pedroflix.home;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.role.RoleManager;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.StatFs;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Control Center pages and their actions. New menus are added here as one {@code page.row(...)}
 * (or {@code page.module(...)}) calling into {@link Actions} or a new page builder.
 * No privileged package mutation happens from the TV: that lives in the ADB optimiser script.
 */
final class LauncherControls {
    private static final int WALLPAPER = 101, EXPORT = 102, IMPORT = 103;
    private static final String BRIDGE = "br.com.pedroflix.home/br.com.pedroflix.home.PedroKeyService";
    private final MainActivity activity;
    private final LauncherPreferences prefs;
    private final ControlPanel panel;
    private final LocalDocuments documents;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    LauncherControls(MainActivity activity) {
        this.activity = activity; prefs = activity.prefs;
        panel = new ControlPanel(activity, activity.design, activity::mappedKey);
        documents = new LocalDocuments(activity);
    }

    boolean visible() { return panel.visible(); }
    void dismiss() { panel.dismiss(); }
    void toggle() { if (panel.visible()) panel.dismiss(); else show(); }
    void close() { panel.dismiss(); io.shutdownNow(); }

    // ------------------------------------------------------------------------- Control Center

    void show() { panel.root(this::center); }

    private void center(ControlPanel.Page page) {
        page.clock(java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL).format(new java.util.Date()));
        page.module("Wi‑Fi", network(), LineIcon.NETWORK, TvDesign.BLUE, () -> system("settings:wifi"));
        page.module("Bluetooth", "Controles e áudio", LineIcon.BLUETOOTH, TvDesign.BLUE, () -> system("settings:bluetooth"));
        page.module("Entradas", inputCount() == 0 ? "Nenhuma" : inputCount() + " HDMI", LineIcon.HDMI, TvDesign.INDIGO, () -> panel.push(this::inputs));
        page.module("Aparência", appearanceSummary(), LineIcon.SCENE, TvDesign.ORANGE, () -> panel.push(this::appearance));
        page.section("PedroTv");
        page.row(LineIcon.REMOTE, TvDesign.ORANGE, "Estúdio do Controle", prefs.keyMap().all().size() + " botões", true, () -> panel.push(this::studio));
        page.row(LineIcon.CHART, TvDesign.GREEN, "Desempenho e memória", ram(), true, () -> panel.push(this::performance));
        page.row(LineIcon.HIDE, TvDesign.GRAY, "Apps ocultos", String.valueOf(prefs.hidden().size()), true, () -> panel.push(this::hiddenApps));
        page.row(LineIcon.SHIELD, TvDesign.BLUE, "Privacidade", "", true, () -> panel.push(this::privacy));
        page.row(LineIcon.BACKUP, TvDesign.TEAL, "Backup e restauração", "", true, () -> panel.push(this::backup));
        page.section("Sistema");
        page.row(LineIcon.GEAR, TvDesign.GRAY, "Configurações da TV", "", true, () -> system("settings:all"));
        page.row(LineIcon.SOUND, TvDesign.PINK, "Som", "", true, () -> system("settings:sound"));
        page.row(LineIcon.GRID, TvDesign.INDIGO, "Tela inicial padrão", homeRole(), true, this::chooseHome);
    }

    private void system(String action) { dismiss(); activity.run(action); }

    private void inputs(ControlPanel.Page page) {
        page.header("Entradas", "Fontes HDMI anunciadas pela TV.");
        int count = 0;
        for (AppRepository.Entry entry : activity.entries) if (entry.input()) {
            count++;
            page.row(LineIcon.HDMI, TvDesign.INDIGO, entry.label, "", false, () -> activity.launch(entry));
        }
        if (count == 0) page.note("Nenhuma entrada HDMI foi informada pelo sistema desta TV.");
    }

    // ------------------------------------------------------------------------- app menu

    /** Options for one app (Menu / Play-Pause while an icon wiggles, or Menu on a focused icon). */
    void appMenu(AppRepository.Entry entry) { panel.root(page -> appPage(page, entry)); }

    private void appPage(ControlPanel.Page page, AppRepository.Entry entry) {
        page.header(entry.label, entry.input() ? "Entrada da televisão" : entry.kind == AppRepository.CONTROL ? "Central de Controle" : entry.id);
        page.row(LineIcon.PLAY, TvDesign.BLUE, "Abrir", "", false, () -> activity.launch(entry));
        if (entry.input()) return;
        page.row(LineIcon.MOVE, TvDesign.ORANGE, "Mover", "Setas + OK", false, () -> activity.startMoveFromMenu(entry));
        page.row(LineIcon.TOP, TvDesign.INDIGO, "Levar para o início", "", false, () -> { activity.moveToTop(entry); dismiss(); });
        page.row(LineIcon.REMOTE, TvDesign.ORANGE, "Abrir com um botão do controle", "", true,
                () -> panel.push(p -> learn(p, entry.action())));
        if (entry.kind == AppRepository.APP && !entry.id.equals(LauncherPolicy.STORE))
            page.row(LineIcon.HIDE, TvDesign.GRAY, "Ocultar", "", false, () -> { prefs.hide(entry.id, true); dismiss(); activity.refreshApps(); });
        if (entry.kind == AppRepository.APP)
            page.row(LineIcon.INFO, TvDesign.GRAY, "Informações e desinstalar", "", true, () -> details(entry.id));
        if (entry.kind == AppRepository.APP) shortcuts(page, entry);
    }

    private void shortcuts(ControlPanel.Page page, AppRepository.Entry entry) {
        if (Build.VERSION.SDK_INT < 25) return;
        android.content.pm.LauncherApps apps = activity.getSystemService(android.content.pm.LauncherApps.class);
        try {
            if (apps == null || !apps.hasShortcutHostPermission()) return;
            android.content.pm.LauncherApps.ShortcutQuery query = new android.content.pm.LauncherApps.ShortcutQuery()
                    .setPackage(entry.id).setQueryFlags(android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC |
                            android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST |
                            android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            List<android.content.pm.ShortcutInfo> shortcuts = apps.getShortcuts(query, android.os.Process.myUserHandle());
            if (shortcuts == null || shortcuts.isEmpty()) return;
            page.section("Atalhos do app");
            for (android.content.pm.ShortcutInfo shortcut : shortcuts) if (shortcut.isEnabled()) {
                CharSequence label = shortcut.getShortLabel(); if (label == null) continue;
                page.row(LineIcon.SPARK, TvDesign.PURPLE, label.toString(), "", false, () -> {
                    try { apps.startShortcut(shortcut, null, null); dismiss(); }
                    catch (RuntimeException error) { activity.report("Atalho indisponível", error); }
                });
            }
        } catch (RuntimeException error) { android.util.Log.w("PedroTv", "Shortcut query: " + error.getClass().getSimpleName()); }
    }

    private void details(String id) { dismiss(); activity.safeStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + id))); }

    // ------------------------------------------------------------------------- Remote Studio

    private boolean bridgeActive() {
        String enabled = Settings.Secure.getString(activity.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        for (String item : enabled.split(":"))
            if (item.equalsIgnoreCase(BRIDGE) || item.equalsIgnoreCase("br.com.pedroflix.home/.PedroKeyService")) return true;
        return false;
    }

    private void studio(ControlPanel.Page page) {
        page.header("Estúdio do Controle", "Dê novas funções aos botões do controle: um toque e outro ao segurar. " +
                "Setas, OK, Voltar, Início, volume e energia nunca são alterados.");
        boolean bridge = bridgeActive();
        page.row(LineIcon.REMOTE, bridge ? TvDesign.GREEN : TvDesign.RED, "Ponte de botões", bridge ? "Ativa" : "Inativa", true,
                () -> system("settings:accessibility"));
        if (!bridge) page.note("Sem a ponte (Acessibilidade → Botões do controle PedroTv), os botões personalizados " +
                "só funcionam com a tela inicial aberta. A ponte não lê a tela; só recebe os botões mapeados.");
        page.row(LineIcon.PLUS, TvDesign.BLUE, "Aprender novo botão", "", true, () -> panel.push(p -> learn(p, null)));
        Map<String, KeyMap.Binding> all = prefs.keyMap().all();
        if (!all.isEmpty()) page.section("Botões personalizados");
        for (Map.Entry<String, KeyMap.Binding> item : all.entrySet()) {
            String id = item.getKey(); KeyMap.Binding binding = item.getValue();
            String value = Actions.label(activity, binding.press) + (binding.hasHold() ? " · segurar: " + Actions.label(activity, binding.hold) : "");
            page.row(null, 0, keyName(id), value, true, () -> panel.push(p -> editKey(p, id)));
        }
        page.section("Padrões");
        page.row(LineIcon.RESET, TvDesign.GRAY, "Restaurar botões de fábrica", "", false, () -> {
            prefs.keyMap(KeyMap.defaults()); panel.refresh();
        });
    }

    /** Waits for one button. Arrows, OK and Back keep working, so this page can always be left. */
    private void learn(ControlPanel.Page page, String preset) {
        page.header("Pressione um botão", preset == null ?
                "Netflix, YouTube, Ajustes, Guia, cores, Fontes… Voltar cancela." :
                "Escolha o botão que vai abrir “" + Actions.label(activity, preset) + "”. Voltar cancela.");
        View pulse = activity.design.glyph(LineIcon.REMOTE, TvDesign.ORANGE, 150);
        android.widget.LinearLayout.LayoutParams params = new android.widget.LinearLayout.LayoutParams(activity.design.px(150), activity.design.px(150));
        params.gravity = android.view.Gravity.CENTER_HORIZONTAL; params.topMargin = activity.design.px(40); params.bottomMargin = activity.design.px(40);
        page.content().addView(pulse, params);
        if (!Spring.reduceMotion) {
            android.animation.ObjectAnimator breathe = android.animation.ObjectAnimator.ofFloat(pulse, "alpha", 1f, .45f);
            breathe.setDuration(900); breathe.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            breathe.setRepeatCount(android.animation.ValueAnimator.INFINITE); breathe.start();
            pulse.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View v) { }
                public void onViewDetachedFromWindow(View v) { breathe.cancel(); }
            });
        }
        page.note(bridgeActive() ? "Funciona com qualquer app aberto." :
                "Ponte inativa: só botões que chegam à tela inicial podem ser aprendidos.");
        KeyRouter.learner = (code, scan) -> {
            String id = KeyMap.id(code, scan);
            // pop = pages to close after saving: this chooser + the "press a button" page.
            if (preset != null) panel.push(p -> chooseAction(p, id, true, preset, 2));
            else panel.push(p -> chooseAction(p, id, false, null, 2));
        };
    }

    /**
     * Picks the action for a press (hold=false) or a hold (hold=true).
     * @param pop pages to close after saving (this page included), back to where the flow began
     */
    private void chooseAction(ControlPanel.Page page, String id, boolean hold, String press, int pop) {
        KeyMap.Binding current = prefs.keyMap().get(id);
        page.header(keyName(id), hold ? "Ao segurar o botão" : "Ao pressionar o botão");
        if (hold) {
            page.row(LineIcon.CHECK, TvDesign.GREEN, "Nada ao segurar", "", false, () -> save(id, press, "", pop));
        } else {
            page.row(LineIcon.RESET, TvDesign.GRAY, "Comportamento original", "", false, () -> {
                KeyMap map = prefs.keyMap(); map.remove(id); prefs.keyMap(map); panel.popAndRefresh(pop);
            });
        }
        page.section("PedroTv e sistema");
        for (Actions.Choice choice : Actions.system()) pick(page, choice.icon, choice.color, choice.label, choice.detail, choice.action, id, hold, press, pop);
        page.section("Apps");
        for (AppRepository.Entry entry : activity.entries) if (entry.kind == AppRepository.APP)
            pick(page, LineIcon.PLAY, TvDesign.BLUE, entry.label, "", entry.action(), id, hold, press, pop);
        boolean inputs = false;
        for (AppRepository.Entry entry : activity.entries) if (entry.input()) {
            if (!inputs) { page.section("Entradas"); inputs = true; }
            pick(page, LineIcon.HDMI, TvDesign.INDIGO, entry.label, "", entry.action(), id, hold, press, pop);
        }
        if (current != null) page.note("Atual: " + Actions.label(activity, current.press) +
                (current.hasHold() ? " · segurar: " + Actions.label(activity, current.hold) : ""));
    }

    private void pick(ControlPanel.Page page, int[] icon, int color, String label, String detail, String action,
                      String id, boolean hold, String press, int pop) {
        page.row(icon, color, label, detail, !hold, () -> {
            if (hold) save(id, press, action, pop);
            else panel.push(p -> chooseAction(p, id, true, action, pop + 1));
        });
    }

    private void save(String id, String press, String hold, int pop) {
        KeyMap map = prefs.keyMap(); map.put(id, press, hold); prefs.keyMap(map);
        panel.popAndRefresh(pop);
        android.widget.Toast.makeText(activity, keyName(id) + " personalizado", android.widget.Toast.LENGTH_SHORT).show();
    }

    private void editKey(ControlPanel.Page page, String id) {
        KeyMap.Binding binding = prefs.keyMap().get(id);
        if (binding == null) { page.header(keyName(id), "Sem personalização."); return; }
        page.header(keyName(id), "Identificador " + id + (id.startsWith("k") ? " · " + KeyEvent.keyCodeToString(KeyMap.keyCode(id)) : " · código de hardware"));
        page.row(LineIcon.PLAY, TvDesign.BLUE, "Ao pressionar", Actions.label(activity, binding.press), true,
                () -> panel.push(p -> chooseAction(p, id, false, null, 2)));
        page.row(LineIcon.CHART, TvDesign.ORANGE, "Ao segurar", binding.hasHold() ? Actions.label(activity, binding.hold) : "Nada", true,
                () -> panel.push(p -> chooseAction(p, id, true, binding.press, 2)));
        page.row(LineIcon.RESET, TvDesign.RED, "Remover personalização", "", false, () -> {
            KeyMap map = prefs.keyMap(); map.remove(id); prefs.keyMap(map); panel.popAndRefresh(1);
        });
    }

    /** Friendly names for the keys TV remotes commonly send; anything else shows its code. */
    static String keyName(String id) {
        if (id.startsWith("s")) return "Botão especial (hardware " + id.substring(1) + ")";
        int code = KeyMap.keyCode(id);
        switch (code) {
            case KeyEvent.KEYCODE_SETTINGS: return "Ajustes (engrenagem)";
            case KeyEvent.KEYCODE_NOTIFICATION: return "Notificações";
            case KeyEvent.KEYCODE_MENU: return "Menu";
            case KeyEvent.KEYCODE_GUIDE: return "Guia";
            case KeyEvent.KEYCODE_TV_INPUT: return "Fontes / Entradas";
            case KeyEvent.KEYCODE_PROG_RED: return "Botão vermelho";
            case KeyEvent.KEYCODE_PROG_GREEN: return "Botão verde";
            case KeyEvent.KEYCODE_PROG_YELLOW: return "Botão amarelo";
            case KeyEvent.KEYCODE_PROG_BLUE: return "Botão azul";
            case KeyEvent.KEYCODE_INFO: return "Info";
            case KeyEvent.KEYCODE_CHANNEL_UP: return "Canal +";
            case KeyEvent.KEYCODE_CHANNEL_DOWN: return "Canal −";
            case KeyEvent.KEYCODE_LAST_CHANNEL: return "Último canal";
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return "Play / Pause";
            case KeyEvent.KEYCODE_MEDIA_PLAY: return "Play";
            case KeyEvent.KEYCODE_MEDIA_PAUSE: return "Pause";
            case KeyEvent.KEYCODE_MEDIA_STOP: return "Stop";
            case KeyEvent.KEYCODE_MEDIA_REWIND: return "Voltar (mídia)";
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return "Avançar (mídia)";
            case KeyEvent.KEYCODE_CAPTIONS: return "Legendas";
            case KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK: return "Faixa de áudio";
            case KeyEvent.KEYCODE_ASSIST: return "Assistente";
            case KeyEvent.KEYCODE_VOICE_ASSIST: return "Microfone";
            case KeyEvent.KEYCODE_SEARCH: return "Busca";
            case KeyEvent.KEYCODE_TV: return "TV";
            case KeyEvent.KEYCODE_ALL_APPS: return "Todos os apps";
            case KeyEvent.KEYCODE_BOOKMARK: return "Favoritos";
            case KeyEvent.KEYCODE_DVR: return "Gravar / DVR";
            default:
                if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) return "Número " + (code - KeyEvent.KEYCODE_0);
                String name = KeyEvent.keyCodeToString(code);
                if (name.startsWith("KEYCODE_")) {
                    String words = name.substring(8).replace('_', ' ').toLowerCase(Locale.ROOT);
                    return "Botão " + Character.toUpperCase(words.charAt(0)) + words.substring(1);
                }
                return "Botão " + code;
        }
    }

    // ------------------------------------------------------------------------- appearance

    private String appearanceSummary() {
        switch (prefs.backdrop()) {
            case "ocean": return "Oceano"; case "dusk": return "Crepúsculo"; case "night": return "Noite";
            case "local": return "Foto"; default: return "Grafite";
        }
    }

    private void appearance(ControlPanel.Page page) {
        page.header("Aparência", "Fundos locais e efeitos curtos. Sem vídeo contínuo nem downloads.");
        page.section("Fundo");
        backdrop(page, "graphite", "Grafite", 0xFF3A3A3F);
        backdrop(page, "ocean", "Oceano", 0xFF0B5A7A);
        backdrop(page, "dusk", "Crepúsculo", 0xFF8A3F6A);
        backdrop(page, "night", "Noite", 0xFF2A2F6B);
        page.row(LineIcon.SCENE, TvDesign.ORANGE, "Escolher foto…", prefs.backdrop().equals("local") ? "Em uso" : "", false,
                () -> pick(WALLPAPER, "image/*", false));
        page.section("Top Shelf e acessibilidade");
        flag(page, "Arte do app no topo", "contextArt", true);
        contentRows(page);
        flag(page, "Reduzir movimento", "reduceMotion", false);
        flag(page, "Reduzir transparência", "reduceTransparency", false);
    }

    /** Top Shelf content published by apps: switch, permission state, and what it costs. */
    private void contentRows(ControlPanel.Page page) {
        boolean on = prefs.flag("appContent", true);
        page.toggle("Conteúdo dos apps no topo", on, () -> {
            prefs.setFlag("appContent", !on); activity.content.forceRefresh(); activity.refreshContent(); panel.refresh();
        });
        if (!on) return;
        AppContent.State state = activity.content.state();
        if (activity.content.needsPermission()) {
            page.row(LineIcon.SHIELD, TvDesign.ORANGE, "Permitir acesso ao conteúdo", "Pendente", false, () -> {
                dismiss(); activity.requestContentPermission();
            });
        } else {
            page.row(LineIcon.SPARK, state == AppContent.State.READY ? TvDesign.GREEN : TvDesign.GRAY, "Fontes de conteúdo",
                    state == AppContent.State.READY ? "Ativas" : "Indisponível nesta TV", false, () -> {
                        activity.content.forceRefresh(); activity.refreshContent(); panel.refresh();
                    });
        }
        page.note("Vídeos recomendados e \"continuar assistindo\" que YouTube, Netflix, Globoplay e outros publicam para a " +
                "tela inicial da TV, pelo canal oficial do Android TV. Sem conta, sem anúncios. As capas são baixadas " +
                "por HTTPS; é o único uso de internet da PedroTv.");
    }

    private void backdrop(ControlPanel.Page page, String name, String label, int color) {
        boolean selected = prefs.backdrop().equals(name);
        page.row(selected ? LineIcon.CHECK : LineIcon.SCENE, color, label, selected ? "Em uso" : "", false, () -> {
            prefs.setText("wallpaper", name); activity.refreshAppearance(); panel.refresh();
        });
    }

    private void flag(ControlPanel.Page page, String label, String key, boolean fallback) {
        boolean on = prefs.flag(key, fallback);
        page.toggle(label, on, () -> { prefs.setFlag(key, !on); activity.refreshAppearance(); panel.refresh(); });
    }

    // ------------------------------------------------------------------------- performance

    private ActivityManager.MemoryInfo memory() {
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        ((ActivityManager) activity.getSystemService(Activity.ACTIVITY_SERVICE)).getMemoryInfo(memory);
        return memory;
    }

    private String ram() {
        ActivityManager.MemoryInfo memory = memory();
        return String.format(Locale.getDefault(), "%d MB livres", memory.availMem / 1048576);
    }

    private String network() {
        ConnectivityManager connectivity = (ConnectivityManager) activity.getSystemService(Activity.CONNECTIVITY_SERVICE);
        NetworkInfo info = connectivity == null ? null : connectivity.getActiveNetworkInfo();
        if (info == null || !info.isConnected()) return "Sem conexão";
        return info.getType() == ConnectivityManager.TYPE_ETHERNET ? "Cabo conectado" : "Conectado";
    }

    private void performance(ControlPanel.Page page) {
        ActivityManager.MemoryInfo memory = memory();
        StatFs disk = new StatFs(activity.getFilesDir().getAbsolutePath());
        page.header("Desempenho e memória", "Leituras do momento. Memória livre varia com os apps em cache; ela não mede fluidez sozinha.");
        page.row(LineIcon.CHART, memory.lowMemory ? TvDesign.RED : TvDesign.GREEN, "Memória disponível",
                String.format(Locale.getDefault(), "%d de %d MB", memory.availMem / 1048576, memory.totalMem / 1048576), false, () -> panel.refresh());
        page.row(LineIcon.BACKUP, TvDesign.TEAL, "Armazenamento livre", disk.getAvailableBytes() / 1048576 / 1024f > 1 ?
                String.format(Locale.getDefault(), "%.1f GB", disk.getAvailableBytes() / 1073741824f) : disk.getAvailableBytes() / 1048576 + " MB",
                false, () -> system("settings:storage"));
        page.row(LineIcon.NETWORK, TvDesign.BLUE, "Rede", network(), false, () -> system("settings:wifi"));
        page.row(LineIcon.INFO, TvDesign.GRAY, "Sistema", "Android " + Build.VERSION.RELEASE + " · " + Build.MODEL, false, () -> { });
        page.section("Ações");
        page.row(LineIcon.SPARK, TvDesign.GREEN, "Liberar memória agora", "Apps em segundo plano", false, this::freeMemory);
        page.row(LineIcon.RESET, TvDesign.GRAY, "Limpar cache de imagens da PedroTv", "", false, () -> {
            activity.repository.clearImages(); activity.refreshApps(); activity.refreshAppearance();
            android.widget.Toast.makeText(activity, "Cache de imagens limpo", android.widget.Toast.LENGTH_SHORT).show();
        });
        page.note("Para remover bloatware, rastreadores e ajustar animações/DNS do sistema, use tools/optimize-tv.ps1 " +
                "pelo computador (ADB). Cada mudança é registrada e reversível.");
    }

    /**
     * Asks Android to end background processes of installed apps (KILL_BACKGROUND_PROCESSES, a
     * normal permission). Cached apps are freed; foreground and system services are untouched.
     * Reports the measured difference instead of claiming a gain.
     */
    private void freeMemory() {
        final long before = memory().availMem;
        final ActivityManager manager = (ActivityManager) activity.getSystemService(Activity.ACTIVITY_SERVICE);
        final java.util.List<String> ids = new java.util.ArrayList<>();
        for (AppRepository.Entry entry : activity.entries) if (entry.kind == AppRepository.APP) ids.add(entry.id);
        io.execute(() -> {
            for (String id : ids) {
                try { manager.killBackgroundProcesses(id); } catch (RuntimeException ignored) { }
            }
            try { Thread.sleep(900); } catch (InterruptedException interrupted) { return; }
            long after = memory().availMem;
            long freed = Math.max(0, after - before) / 1048576;
            activity.main.post(() -> {
                if (activity.closed) return;
                android.widget.Toast.makeText(activity, freed > 0 ? "+" + freed + " MB livres (" + after / 1048576 + " MB disponíveis)" :
                        "Nada a liberar agora: o Android já tinha recuperado essa memória", android.widget.Toast.LENGTH_LONG).show();
                if (panel.visible()) panel.refresh();
            });
        });
    }

    // ------------------------------------------------------------------------- privacy & apps

    private void privacy(ControlPanel.Page page) {
        page.header("Privacidade", "Sem anúncios, telemetria ou contas. A internet só é usada para baixar as capas que os " +
                "próprios apps publicam para o topo da tela (desligue em Aparência). Preferências ficam no aparelho.");
        page.row(LineIcon.SHIELD, dnsActive() ? TvDesign.GREEN : TvDesign.GRAY, "Bloqueio de rastreadores (DNS)", dnsSummary(), false, () -> { });
        page.note("O DNS privado bloqueia domínios de anúncios e rastreamento em todo o sistema. Esta TV não exibe essa opção " +
                "nas configurações: ative com tools/optimize-tv.ps1 -PrivateDns adguard.");
        page.row(LineIcon.HIDE, TvDesign.GRAY, "Permissões dos apps", "", true, () -> system("settings:apps"));
        page.row(LineIcon.REMOTE, TvDesign.ORANGE, "Ponte de botões", bridgeActive() ? "Ativa" : "Inativa", true, () -> system("settings:accessibility"));
    }

    private String dnsMode() {
        try { return Settings.Global.getString(activity.getContentResolver(), "private_dns_mode"); }
        catch (RuntimeException restricted) { return null; }
    }
    private boolean dnsActive() { return "hostname".equals(dnsMode()); }
    private String dnsSummary() {
        String mode = dnsMode();
        if (mode == null) return "Desconhecido";
        if (!mode.equals("hostname")) return "Inativo";
        try {
            String host = Settings.Global.getString(activity.getContentResolver(), "private_dns_specifier");
            return host == null ? "Ativo" : host;
        } catch (RuntimeException restricted) { return "Ativo"; }
    }

    private void hiddenApps(ControlPanel.Page page) {
        page.header("Apps ocultos", "Ocultar não desativa nem desinstala. A Play Store e os Ajustes ficam sempre visíveis.");
        int count = 0;
        for (AppRepository.Entry entry : activity.entries) if (prefs.hidden().contains(entry.id)) {
            count++;
            page.row(LineIcon.HIDE, TvDesign.GRAY, entry.label, "Mostrar", false, () -> {
                prefs.hide(entry.id, false); activity.refreshApps(); panel.refresh();
            });
        }
        if (count == 0) page.note("Nenhum app oculto. Para ocultar, aperte Menu sobre um app.");
        page.section("Ordem");
        page.row(LineIcon.RESET, TvDesign.GRAY, "Restaurar ordem padrão", "", false, () -> {
            prefs.resetOrder(); activity.refreshApps(); dismiss();
        });
    }

    private String homeRole() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager roles = activity.getSystemService(RoleManager.class);
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) return roles.isRoleHeld(RoleManager.ROLE_HOME) ? "PedroTv" : "Outro app";
        }
        return "";
    }

    private void chooseHome() {
        dismiss();
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager roles = activity.getSystemService(RoleManager.class);
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                if (roles.isRoleHeld(RoleManager.ROLE_HOME)) { activity.message("A PedroTv já é a tela inicial padrão."); return; }
                try { activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 104); return; }
                catch (android.content.ActivityNotFoundException | SecurityException error) { activity.report("Seleção de tela inicial indisponível", error); }
            }
        }
        activity.safeStart(new Intent(Settings.ACTION_HOME_SETTINGS));
    }

    private int inputCount() { int n = 0; for (AppRepository.Entry entry : activity.entries) if (entry.input()) n++; return n; }

    // ------------------------------------------------------------------------- backup & files

    private void backup(ControlPanel.Page page) {
        page.header("Backup e restauração", "Ordem dos apps, ocultos, aparência e botões do controle. Não inclui a foto de fundo.");
        page.row(LineIcon.BACKUP, TvDesign.TEAL, "Exportar preferências", "", false, () -> pick(EXPORT, "application/json", true));
        page.row(LineIcon.RESET, TvDesign.ORANGE, "Restaurar de um arquivo…", "", true, () -> panel.push(p -> {
            p.header("Restaurar backup?", "As preferências atuais só são substituídas depois que o arquivo for validado.");
            p.row(LineIcon.BACKUP, TvDesign.TEAL, "Escolher arquivo", "", false, () -> pick(IMPORT, "application/json", false));
            p.row(null, 0, "Cancelar", "", false, panel::back);
        }));
    }

    private void pick(int request, String mime, boolean create) {
        Intent intent = new Intent(create ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(mime);
        if (create) intent.putExtra(Intent.EXTRA_TITLE, "pedrotv-preferencias.json");
        try { activity.startActivityForResult(intent, request); dismiss(); }
        catch (android.content.ActivityNotFoundException | SecurityException error) { activity.report("Esta TV não oferece seletor de arquivos compatível", error); }
    }

    void loadWallpaper() {
        io.execute(() -> {
            try {
                android.graphics.Bitmap image = documents.loadWallpaper();
                activity.main.post(() -> {
                    if (!activity.closed && prefs.backdrop().equals("local")) {
                        if (image != null) activity.showWallpaper(image); else activity.message("Foto indisponível. Escolha outro fundo.");
                    }
                });
            } catch (java.io.IOException | OutOfMemoryError error) { failure("Não foi possível carregar o fundo", error); }
        });
    }

    void result(int request, int result, Intent data) {
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        if (request < WALLPAPER || request > IMPORT) return;
        Uri uri = data.getData(); activity.message("Processando arquivo…");
        io.execute(() -> {
            try {
                if (request == WALLPAPER) { documents.importWallpaper(uri); prefs.setText("wallpaper", "local"); }
                else if (request == EXPORT) documents.writeBackup(uri, prefs.backup());
                else prefs.restore(documents.readBackup(uri));
                activity.main.post(() -> { if (!activity.closed) { activity.refreshAppearance(); activity.refreshApps(); activity.message("Concluído"); } });
            } catch (java.io.IOException | org.json.JSONException | SecurityException | OutOfMemoryError error) {
                failure("Arquivo inválido ou indisponível; nada foi alterado", error);
            }
        });
    }

    private void failure(String message, Throwable error) { activity.main.post(() -> { if (!activity.closed) activity.report(message, error); }); }

}
