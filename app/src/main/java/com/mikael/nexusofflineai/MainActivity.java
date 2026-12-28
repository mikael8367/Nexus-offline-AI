package com.mikael.nexusofflineai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Native mobile UI for Nexus Offline AI.
 * The current JNI layer initializes llama.cpp only. The interface reports
 * that limitation honestly and does not simulate generated AI responses.
 */
public final class MainActivity extends Activity {
    private static final int REQUEST_GGUF = 101;
    private static final int REQUEST_ATTACHMENT = 102;
    private static final int REQUEST_DICTATION = 103;
    private static final String PREFS = "nexus_local_store";
    private static boolean nativeLibraryLoaded;

    static {
        try {
            System.loadLibrary("nexus_inference");
            nativeLibraryLoaded = true;
        } catch (UnsatisfiedLinkError ignored) {
            nativeLibraryLoaded = false;
        }
    }

    private final ArrayList<Conversation> conversations = new ArrayList<>();
    private final ArrayList<ModelFile> models = new ArrayList<>();
    private String activeChatId = "";
    private String activeTab = "home";
    private String selectedModelUri = "";
    private String searchQuery = "";
    private String pendingAttachmentName = "";
    private String draftText = "";
    private String pendingAttachmentUri = "";
    private boolean darkMode = true;
    private EditText composeInput;
    private LinearLayout historyRows;
    private LinearLayout modelRows;

    public native String nativeEngineStatus();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        loadData();
        renderTab("home");
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateSystemBars();
    }

    @Override
    public void onBackPressed() {
        if (isChatVisible()) renderTab("history");
        else if (!"home".equals(activeTab)) renderTab("home");
        else super.onBackPressed();
    }

    private boolean isChatVisible() {
        return composeInput != null;
    }

    // Navigation

    private void renderTab(String tab) {
        activeTab = tab;
        composeInput = null;
        draftText = "";
        pendingAttachmentName = "";
        pendingAttachmentUri = "";

        LinearLayout root = vertical();
        root.setBackgroundColor(bg());

        FrameLayout host = new FrameLayout(this);
        root.addView(host, new LinearLayout.LayoutParams(-1, 0, 1f));

        View page;
        switch (tab) {
            case "history": page = historyScreen(); break;
            case "models": page = modelsScreen(); break;
            case "settings": page = settingsScreen(); break;
            default:
                activeTab = "home";
                page = homeScreen();
                break;
        }
        host.addView(page, new FrameLayout.LayoutParams(-1, -1));
        root.addView(bottomNavigation(), new LinearLayout.LayoutParams(-1, dp(70)));
        setContentView(root);
        updateSystemBars();
        animateIn(page, 0);
    }

    private LinearLayout bottomNavigation() {
        LinearLayout nav = horizontal();
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(dp(8), dp(7), dp(8), dp(8));
        nav.setBackgroundColor(navColor());

        String[][] items = {
                {"⌂", "Início", "home"},
                {"◷", "Histórico", "history"},
                {"▤", "Modelos", "models"},
                {"⚙", "Ajustes", "settings"}
        };
        for (String[] item : items) {
            boolean selected = activeTab.equals(item[2]);
            LinearLayout cell = vertical();
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(3), dp(4), dp(3), dp(2));
            cell.setBackground(round(selected ? navSelected() : navColor(),
                    stroke(), 17));
            TextView icon = label(item[0], 21,
                    selected ? accent() : muted(), true);
            icon.setGravity(Gravity.CENTER);
            TextView caption = label(item[1], 11,
                    selected ? fg() : muted(), selected);
            caption.setGravity(Gravity.CENTER);
            cell.addView(icon);
            cell.addView(caption);
            cell.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1f));
            cell.setOnClickListener(v -> {
                v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(65)
                        .withEndAction(() -> {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(100).start();
                            renderTab(item[2]);
                        }).start();
            });
            nav.addView(cell);
        }
        animateIn(nav, 35);
        return nav;
    }

    // Home

    private View homeScreen() {
        LinearLayout page = vertical();
        page.addView(toolbar("Nexus Offline AI",
                "IA local no seu dispositivo", this::newChat));

        LinearLayout body = vertical();
        body.setPadding(dp(18), dp(15), dp(18), dp(25));
        body.addView(label("Olá! O que vamos criar hoje?", 25, fg(), true));
        space(body, 7);
        body.addView(label("Converse com modelos GGUF diretamente no Android.",
                14, muted(), false));
        space(body, 19);

        LinearLayout modelCard = card();
        modelCard.addView(eyebrow("MODELO LOCAL"));
        space(modelCard, 8);
        ModelFile selected = selectedModel();
        modelCard.addView(label(selected == null
                ? "Nenhum modelo selecionado" : selected.name, 18, fg(), true));
        space(modelCard, 6);
        modelCard.addView(label(selected == null
                ? "Importe um arquivo .gguf para preparar sua biblioteca local."
                : "Arquivo registrado. O carregamento pelo motor ainda está em integração.",
                13, muted(), false));
        space(modelCard, 13);
        modelCard.addView(actionButton("＋  Importar modelo GGUF", true,
                this::openGgufPicker));
        body.addView(modelCard);

        space(body, 22);
        body.addView(sectionTitle("Comece por uma ideia",
                "Atalhos para iniciar uma conversa"));
        space(body, 10);

        LinearLayout quickOne = horizontal();
        quickOne.addView(quickCard("⌘", "Programação",
                "Ajude-me a programar e revisar código."), weighted());
        horizontalSpace(quickOne, 9);
        quickOne.addView(quickCard("▧", "Explicar código",
                "Explique este código passo a passo."), weighted());
        body.addView(quickOne);

        space(body, 9);
        LinearLayout quickTwo = horizontal();
        quickTwo.addView(quickCard("✎", "Escrita",
                "Ajude-me a organizar e melhorar este texto."), weighted());
        horizontalSpace(quickTwo, 9);
        quickTwo.addView(quickCard("◎", "Ideias",
                "Vamos pensar em ideias para um projeto."), weighted());
        body.addView(quickTwo);

        space(body, 22);
        body.addView(sectionTitle("Conversas recentes",
                "Histórico salvo neste aparelho"));
        space(body, 9);
        if (conversations.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(label("Ainda não há conversas", 15, fg(), true));
            space(empty, 5);
            empty.addView(label("Toque no botão + para começar.", 13, muted(), false));
            body.addView(empty);
        } else {
            int count = Math.min(3, conversations.size());
            for (int i = 0; i < count; i++) {
                body.addView(conversationRow(conversations.get(i)));
                space(body, 8);
            }
            body.addView(actionButton("Ver todo o histórico", false,
                    () -> renderTab("history")));
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return page;
    }

    private LinearLayout quickCard(String icon, String title, String prompt) {
        LinearLayout item = card();
        item.setMinimumHeight(dp(100));
        item.addView(label(icon, 21, accent(), true));
        space(item, 7);
        item.addView(label(title, 14, fg(), true));
        space(item, 3);
        item.addView(label("Iniciar conversa", 11, muted(), false));
        item.setOnClickListener(v -> newChatWithPrompt(prompt));
        animateIn(item, 35);
        return item;
    }

    // History

    private View historyScreen() {
        LinearLayout page = vertical();
        page.addView(toolbar("Histórico",
                "Conversas salvas neste dispositivo", this::newChat));

        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(14);
        search.setTextColor(fg());
        search.setHintTextColor(muted());
        search.setHint("⌕  Buscar nas conversas");
        search.setPadding(dp(14), 0, dp(14), 0);
        search.setBackground(round(surface(), stroke(), 15));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(48));
        searchParams.setMargins(dp(16), dp(12), dp(16), dp(12));
        page.addView(search, searchParams);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        historyRows = vertical();
        historyRows.setPadding(dp(16), dp(2), dp(16), dp(20));
        refreshHistoryRows();
        scroll.addView(historyRows);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                refreshHistoryRows();
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        return page;
    }

    private void refreshHistoryRows() {
        if (historyRows == null) return;
        historyRows.removeAllViews();
        int found = 0;
        for (Conversation chat : conversations) {
            StringBuilder text = new StringBuilder(chat.title.toLowerCase(Locale.ROOT));
            for (Message message : chat.messages) {
                text.append(' ').append(message.text.toLowerCase(Locale.ROOT));
            }
            if (!searchQuery.isEmpty()
                    && !text.toString().contains(searchQuery)) continue;
            View row = conversationRow(chat);
            animateIn(row, Math.min(found, 8) * 32L);
            historyRows.addView(row);
            space(historyRows, 9);
            found++;
        }
        if (found == 0) {
            LinearLayout empty = card();
            empty.addView(label(searchQuery.isEmpty()
                    ? "Seu histórico está vazio" : "Nenhuma conversa encontrada",
                    15, fg(), true));
            space(empty, 5);
            empty.addView(label(searchQuery.isEmpty()
                    ? "As conversas que você iniciar aparecerão aqui."
                    : "Tente pesquisar por outra palavra.", 13, muted(), false));
            historyRows.addView(empty);
        }
    }

    private View conversationRow(Conversation chat) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), dp(12), dp(10), dp(12));
        row.setBackground(round(surface(), stroke(), 16));

        LinearLayout info = vertical();
        info.addView(label(chat.title, 14, fg(), true));
        space(info, 4);
        String preview = chat.messages.isEmpty()
                ? "Conversa nova" : chat.messages.get(chat.messages.size() - 1).text;
        if (preview.length() > 65) preview = preview.substring(0, 62) + "...";
        info.addView(label(preview, 12, muted(), false));
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView more = label("⋯", 23, muted(), true);
        more.setGravity(Gravity.CENTER);
        row.addView(more, new LinearLayout.LayoutParams(dp(36), dp(40)));
        row.setOnClickListener(v -> openConversation(chat.id));
        row.setOnLongClickListener(v -> {
            showConversationMenu(chat);
            return true;
        });
        more.setOnClickListener(v -> showConversationMenu(chat));
        row.setOnTouchListener((view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.985f).scaleY(0.985f).setDuration(80).start();
            } else if (event.getAction() == android.view.MotionEvent.ACTION_UP
                    || event.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(130).start();
            }
            return false;
        });
        return row;
    }

    // Models

    private View modelsScreen() {
        LinearLayout page = vertical();
        page.addView(toolbar("Modelos", "Biblioteca de arquivos GGUF",
                this::openGgufPicker));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = vertical();
        body.setPadding(dp(16), dp(14), dp(16), dp(24));

        LinearLayout engine = card();
        engine.addView(eyebrow("MOTOR DE INFERÊNCIA"));
        space(engine, 8);
        engine.addView(label("llama.cpp • CPU / ARM64", 17, fg(), true));
        space(engine, 5);
        engine.addView(label("O backend nativo está preparado. Abertura do GGUF, contexto e geração de texto ainda precisam ser conectados.",
                13, muted(), false));
        body.addView(engine);

        space(body, 19);
        body.addView(sectionTitle("Seus modelos",
                models.size() + " arquivo(s) registrado(s)"));
        space(body, 9);
        modelRows = vertical();
        refreshModelRows();
        body.addView(modelRows);
        space(body, 11);
        body.addView(actionButton("＋  Adicionar arquivo GGUF", true,
                this::openGgufPicker));

        space(body, 17);
        LinearLayout tip = card();
        tip.addView(label("Sobre os arquivos GGUF", 14, fg(), true));
        space(tip, 6);
        tip.addView(label("O arquivo é escolhido pelo seletor do Android e registrado localmente. Nesta versão, ele ainda não é carregado nem executado.",
                13, muted(), false));
        body.addView(tip);

        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return page;
    }

    private void refreshModelRows() {
        if (modelRows == null) return;
        modelRows.removeAllViews();
        if (models.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(label("Nenhum GGUF importado", 14, fg(), true));
            space(empty, 5);
            empty.addView(label("Adicione um arquivo para ele aparecer nesta lista.",
                    12, muted(), false));
            modelRows.addView(empty);
            return;
        }

        for (ModelFile model : models) {
            LinearLayout item = horizontal();
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(13), dp(11), dp(10), dp(11));
            item.setBackground(round(surface(), stroke(), 16));

            LinearLayout details = vertical();
            details.addView(label(model.name, 13, fg(), true));
            space(details, 4);
            details.addView(label(model.uri.equals(selectedModelUri)
                    ? "Selecionado • ainda não carregado"
                    : "GGUF • armazenado localmente",
                    11, model.uri.equals(selectedModelUri) ? accent() : muted(), false));
            item.addView(details, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView more = label("⋯", 22, muted(), true);
            more.setGravity(Gravity.CENTER);
            item.addView(more, new LinearLayout.LayoutParams(dp(36), dp(40)));
            animateIn(item, Math.min(modelRows.getChildCount(), 8) * 30L);
            item.setOnClickListener(v -> {
                selectedModelUri = model.uri;
                saveData();
                renderTab("models");
                Toast.makeText(this, "Selecionado. Ainda não carregado na memória.",
                        Toast.LENGTH_LONG).show();
            });
            more.setOnClickListener(v -> showModelMenu(model));
            modelRows.addView(item);
            space(modelRows, 8);
        }
    }

    // Settings

    private View settingsScreen() {
        LinearLayout page = vertical();
        page.addView(toolbar("Ajustes", "Preferências do aplicativo", null));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = vertical();
        body.setPadding(dp(16), dp(14), dp(16), dp(24));

        body.addView(sectionTitle("Aparência", "Personalize a interface"));
        space(body, 9);
        LinearLayout themeCard = horizontal();
        themeCard.setGravity(Gravity.CENTER_VERTICAL);
        themeCard.setPadding(dp(15), dp(12), dp(14), dp(12));
        themeCard.setBackground(round(surface(), stroke(), 16));
        LinearLayout themeInfo = vertical();
        themeInfo.addView(label("Tema escuro", 14, fg(), true));
        space(themeInfo, 4);
        themeInfo.addView(label("Reduz o brilho da interface", 12, muted(), false));
        themeCard.addView(themeInfo, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch themeSwitch = new Switch(this);
        themeSwitch.setChecked(darkMode);
        themeSwitch.setOnCheckedChangeListener((button, checked) -> {
            darkMode = checked;
            saveData();
            renderTab("settings");
        });
        themeCard.addView(themeSwitch);
        body.addView(themeCard);

        space(body, 20);
        body.addView(sectionTitle("Motor local", "Estado técnico"));
        space(body, 9);
        LinearLayout engine = card();
        engine.addView(label("Diagnóstico nativo", 15, fg(), true));
        space(engine, 5);
        TextView diagnostic = label(nativeLibraryLoaded
                ? "Biblioteca JNI carregada. Diagnóstico ainda não executado."
                : "Biblioteca JNI não encontrada nesta instalação.",
                12, muted(), false);
        engine.addView(diagnostic);
        space(engine, 12);
        engine.addView(actionButton("Executar diagnóstico", false, () -> {
            if (!nativeLibraryLoaded) {
                diagnostic.setText("A biblioteca nexus_inference não foi carregada. Verifique a compilação NDK/CMake.");
                return;
            }
            try {
                diagnostic.setText(nativeEngineStatus());
            } catch (Throwable error) {
                diagnostic.setText("Falha no diagnóstico nativo: "
                        + error.getClass().getSimpleName());
            }
        }));
        body.addView(engine);

        space(body, 20);
        body.addView(sectionTitle("Privacidade", "Arquivos e conversas"));
        space(body, 9);
        LinearLayout privacy = card();
        privacy.addView(label("Armazenamento local", 14, fg(), true));
        space(privacy, 5);
        privacy.addView(label("O histórico e a lista de modelos ficam nas preferências locais do app. Os anexos são escolhidos pelo seletor do Android; esta versão não os envia a servidores.",
                12, muted(), false));
        body.addView(privacy);

        space(body, 20);
        body.addView(sectionTitle("Sobre", "Informações do aplicativo"));
        space(body, 9);
        LinearLayout about = card();
        about.addView(label("Nexus Offline AI", 15, fg(), true));
        space(about, 4);
        about.addView(label("Versão " + BuildConfig.VERSION_NAME
                + " • Android nativo • Java + C++", 12, muted(), false));
        space(about, 7);
        about.addView(label("A interface está pronta para evoluir. O carregador GGUF e a geração de texto ainda não estão disponíveis.",
                12, muted(), false));
        body.addView(about);

        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return page;
    }

    // Chat

    private void newChat() {
        Conversation chat = new Conversation();
        chat.id = String.valueOf(System.currentTimeMillis());
        chat.title = "Nova conversa";
        conversations.add(0, chat);
        activeChatId = chat.id;
        saveData();
        renderChat();
    }

    private void newChatWithPrompt(String prompt) {
        newChat();
        if (composeInput != null) composeInput.setText(prompt);
    }

    private void openConversation(String id) {
        activeChatId = id;
        renderChat();
    }

    private Conversation activeConversation() {
        for (Conversation chat : conversations) {
            if (chat.id.equals(activeChatId)) return chat;
        }
        return null;
    }

    private void renderChat() {
        Conversation chat = activeConversation();
        if (chat == null) {
            newChat();
            return;
        }

        LinearLayout root = vertical();
        root.setBackgroundColor(bg());

        LinearLayout top = horizontal();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView back = label("‹", 30, fg(), false);
        back.setGravity(Gravity.CENTER);
        top.addView(back, new LinearLayout.LayoutParams(dp(40), dp(42)));
        back.setOnClickListener(v -> renderTab("history"));

        LinearLayout titleBox = vertical();
        titleBox.setGravity(Gravity.CENTER);
        titleBox.addView(label(chat.title, 14, fg(), true));
        space(titleBox, 3);
        ModelFile selected = selectedModel();
        TextView picker = label(selected == null ? "Escolher modelo  ▾"
                : selected.name + "  ▾", 11, muted(), false);
        titleBox.addView(picker);
        picker.setOnClickListener(v -> showModelPicker());
        top.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView more = label("⋯", 25, fg(), true);
        more.setGravity(Gravity.CENTER);
        top.addView(more, new LinearLayout.LayoutParams(dp(40), dp(42)));
        more.setOnClickListener(v -> showConversationMenu(chat));
        root.addView(top);
        animateIn(top, 0);

        ScrollView messagesScroll = new ScrollView(this);
        messagesScroll.setFillViewport(true);
        LinearLayout messages = vertical();
        messages.setPadding(dp(16), dp(10), dp(16), dp(18));

        if (chat.messages.isEmpty()) {
            LinearLayout welcome = vertical();
            welcome.setGravity(Gravity.CENTER);
            welcome.setPadding(dp(18), dp(38), dp(18), dp(20));
            TextView mark = label("✣", 36, accent(), true);
            mark.setGravity(Gravity.CENTER);
            welcome.addView(mark);
            space(welcome, 9);
            welcome.addView(label("Como posso ajudar?", 21, fg(), true));
            space(welcome, 6);
            welcome.addView(label("Escolha um modelo ou importe um GGUF para preparar sua biblioteca.",
                    13, muted(), false));
            animateIn(welcome, 60);
            messages.addView(welcome);
        } else {
            int messageIndex = 0;
            for (Message message : chat.messages) {
                View bubble = messageView(message);
                animateIn(bubble, Math.min(messageIndex, 6) * 28L);
                messages.addView(bubble);
                space(messages, 12);
                messageIndex++;
            }
        }

        messagesScroll.addView(messages);
        root.addView(messagesScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        View composerView = composer();
        root.addView(composerView);
        animateIn(composerView, 45);
        setContentView(root);
        updateSystemBars();
        messagesScroll.post(() -> messagesScroll.fullScroll(View.FOCUS_DOWN));
    }

    private View messageView(Message message) {
        LinearLayout wrapper = vertical();
        wrapper.setGravity("user".equals(message.role) ? Gravity.END : Gravity.START);

        LinearLayout bubble = vertical();
        bubble.setPadding(dp(14), dp(11), dp(14), dp(11));
        bubble.setBackground(round("user".equals(message.role) ? userBubble() : surface(),
                "user".equals(message.role) ? userBubble() : stroke(), 18));
        TextView body = label(message.text, 14, fg(), false);
        body.setTextIsSelectable(true);
        body.setMaxWidth(dp(310));
        bubble.addView(body);
        if (!message.attachmentName.isEmpty()) {
            space(bubble, 8);
            bubble.addView(label("📎  " + message.attachmentName, 12, accent(), true));
        }
        wrapper.addView(bubble);
        bubble.setOnTouchListener((view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.99f).scaleY(0.99f).setDuration(70).start();
            } else if (event.getAction() == android.view.MotionEvent.ACTION_UP
                    || event.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            }
            return false;
        });

        if ("assistant".equals(message.role)) {
            LinearLayout actions = horizontal();
            actions.setPadding(dp(4), dp(4), 0, 0);
            TextView copy = label("Copiar", 11, muted(), false);
            TextView share = label("Compartilhar", 11, muted(), false);
            actions.addView(copy);
            horizontalSpace(actions, 14);
            actions.addView(share);
            copy.setOnClickListener(v -> copyText(message.text));
            share.setOnClickListener(v -> shareText(message.text));
            wrapper.addView(actions);
        }
        return wrapper;
    }

    private View composer() {
        LinearLayout outer = vertical();
        outer.setPadding(dp(12), dp(7), dp(12), dp(10));
        outer.setBackgroundColor(bg());

        if (!pendingAttachmentName.isEmpty()) {
            LinearLayout attachment = horizontal();
            attachment.setGravity(Gravity.CENTER_VERTICAL);
            attachment.setPadding(dp(11), dp(6), dp(9), dp(6));
            attachment.setBackground(round(surface(), stroke(), 12));
            attachment.addView(label("📎  " + pendingAttachmentName,
                    11, fg(), true), new LinearLayout.LayoutParams(0, -2, 1f));
            TextView remove = label("×", 20, muted(), true);
            attachment.addView(remove);
            remove.setOnClickListener(v -> {
                draftText = composeInput == null ? draftText : composeInput.getText().toString();
                pendingAttachmentName = "";
                pendingAttachmentUri = "";
                renderChat();
            });
            outer.addView(attachment);
            space(outer, 7);
        }

        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(7), dp(5), dp(7), dp(5));
        bar.setBackground(round(composerColor(), stroke(), 19));

        TextView attach = label("＋", 24, muted(), false);
        attach.setGravity(Gravity.CENTER);
        bar.addView(attach, new LinearLayout.LayoutParams(dp(38), dp(42)));
        attach.setOnClickListener(v -> openAttachmentPicker());

        composeInput = new EditText(this);
        composeInput.setTextColor(fg());
        composeInput.setHintTextColor(muted());
        composeInput.setHint("Mensagem para o Nexus...");
        composeInput.setTextSize(14);
        composeInput.setSingleLine(false);
        composeInput.setMinLines(1);
        composeInput.setMaxLines(4);
        composeInput.setPadding(dp(5), dp(7), dp(5), dp(7));
        composeInput.setBackgroundColor(0x00000000);
        if (!draftText.isEmpty()) {
            composeInput.setText(draftText);
            composeInput.setSelection(composeInput.getText().length());
            draftText = "";
        }
        bar.addView(composeInput, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView dictate = label("◉", 19, muted(), true);
        dictate.setGravity(Gravity.CENTER);
        bar.addView(dictate, new LinearLayout.LayoutParams(dp(35), dp(42)));
        dictate.setOnClickListener(v -> startDictation());

        TextView send = label("↑", 23, 0xFFFFFFFF, true);
        send.setGravity(Gravity.CENTER);
        send.setBackground(round(accent(), accent(), 15));
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(dp(40), dp(40));
        sendParams.setMargins(dp(4), 0, 0, 0);
        bar.addView(send, sendParams);
        send.setOnClickListener(v -> sendMessage());

        outer.addView(bar);
        TextView note = label("O motor GGUF ainda não está conectado; esta versão não gera respostas de IA.",
                10, muted(), false);
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(5);
        outer.addView(note, noteParams);
        return outer;
    }

    private void sendMessage() {
        if (composeInput == null) return;
        String value = composeInput.getText().toString().trim();
        if (value.isEmpty() && pendingAttachmentName.isEmpty()) return;
        Conversation chat = activeConversation();
        if (chat == null) return;

        Message user = new Message();
        user.role = "user";
        user.text = value.isEmpty() ? "Anexo enviado." : value;
        user.attachmentName = pendingAttachmentName;
        user.attachmentUri = pendingAttachmentUri;
        chat.messages.add(user);

        if (chat.messages.size() == 1 && "Nova conversa".equals(chat.title)) {
            String title = user.text.replace('\n', ' ').trim();
            chat.title = title.length() > 36
                    ? title.substring(0, 33) + "..." : title;
        }

        Message notice = new Message();
        notice.role = "assistant";
        notice.text = "Sua mensagem foi salva no histórico local. Ainda não gerei uma resposta de IA: o carregador GGUF e a geração incremental do llama.cpp ainda não foram conectados.";
        if (!pendingAttachmentName.isEmpty()) {
            notice.text += " O anexo foi registrado, mas a leitura do conteúdo também ainda não está implementada.";
        }
        chat.messages.add(notice);

        pendingAttachmentName = "";
        pendingAttachmentUri = "";
        draftText = "";
        saveData();
        hideKeyboard();
        renderChat();
    }

    private void showModelPicker() {
        if (composeInput != null) draftText = composeInput.getText().toString();
        if (models.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Nenhum modelo disponível")
                    .setMessage("Importe um GGUF na aba Modelos. O carregamento ainda está em desenvolvimento.")
                    .setNegativeButton("Fechar", null)
                    .setPositiveButton("Importar GGUF", (d, w) -> openGgufPicker())
                    .show();
            return;
        }
        String[] names = new String[models.size()];
        for (int i = 0; i < models.size(); i++) names[i] = models.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle("Selecionar arquivo GGUF")
                .setItems(names, (d, which) -> {
                    selectedModelUri = models.get(which).uri;
                    saveData();
                    renderChat();
                    Toast.makeText(this,
                            "Arquivo selecionado; ainda não carregado na memória.",
                            Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Importar outro", (d, w) -> openGgufPicker())
                .show();
    }

    // File picker and Android speech-to-text

    private void openGgufPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/octet-stream", "application/gzip", "*/*"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_GGUF);
        } catch (Exception error) {
            toast("Não foi possível abrir o seletor de arquivos.");
        }
    }

    private void openAttachmentPicker() {
        if (composeInput != null) draftText = composeInput.getText().toString();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_ATTACHMENT);
        } catch (Exception error) {
            toast("Não foi possível abrir o seletor de anexos.");
        }
    }

    private void startDictation() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale sua mensagem");
        try {
            startActivityForResult(intent, REQUEST_DICTATION);
        } catch (Exception error) {
            toast("Não há serviço de reconhecimento de voz disponível.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;

        if (requestCode == REQUEST_DICTATION) {
            ArrayList<String> results = data.getStringArrayListExtra(
                    RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty() && composeInput != null) {
                composeInput.setText(results.get(0));
                composeInput.setSelection(composeInput.getText().length());
            }
            return;
        }

        Uri uri = data.getData();
        if (uri == null) return;
        keepReadPermission(uri, data);

        if (requestCode == REQUEST_GGUF) {
            String name = displayName(uri);
            if (!name.toLowerCase(Locale.ROOT).endsWith(".gguf")) {
                toast("Selecione um arquivo com extensão .gguf.");
                return;
            }
            boolean exists = false;
            for (ModelFile model : models) {
                if (model.uri.equals(uri.toString())) exists = true;
            }
            if (!exists) {
                ModelFile model = new ModelFile();
                model.name = name;
                model.uri = uri.toString();
                models.add(model);
            }
            selectedModelUri = uri.toString();
            saveData();
            if (isChatVisible()) renderChat();
            else renderTab("models");
            new AlertDialog.Builder(this)
                    .setTitle("Arquivo registrado")
                    .setMessage("O arquivo foi adicionado à biblioteca. O carregador GGUF ainda não está conectado, então o modelo não pode ser executado nesta versão.")
                    .setPositiveButton("Entendi", null)
                    .show();
        } else if (requestCode == REQUEST_ATTACHMENT) {
            pendingAttachmentUri = uri.toString();
            pendingAttachmentName = displayName(uri);
            renderChat();
        }
    }

    private void keepReadPermission(Uri uri, Intent data) {
        try {
            int flags = data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION;
            getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (SecurityException | IllegalArgumentException ignored) {
            // Some document providers offer temporary, non-persistable access.
        }
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) return cursor.getString(column);
            }
        } catch (Exception ignored) { }
        String last = uri.getLastPathSegment();
        return last == null ? "arquivo" : last;
    }

    // Conversation and model menus

    private void showConversationMenu(Conversation chat) {
        if (composeInput != null) draftText = composeInput.getText().toString();
        String[] options = {"Renomear", "Excluir"};
        new AlertDialog.Builder(this).setTitle(chat.title).setItems(options,
                (dialog, which) -> {
                    if (which == 0) renameConversation(chat);
                    else confirmDeleteConversation(chat);
                }).show();
    }

    private void renameConversation(Conversation chat) {
        EditText input = new EditText(this);
        input.setText(chat.title);
        input.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Renomear conversa")
                .setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Salvar", (d, w) -> {
                    String title = input.getText().toString().trim();
                    if (!title.isEmpty()) {
                        chat.title = title;
                        saveData();
                        if (isChatVisible()) renderChat();
                        else renderTab(activeTab);
                    }
                }).show();
    }

    private void confirmDeleteConversation(Conversation chat) {
        new AlertDialog.Builder(this).setTitle("Excluir conversa?")
                .setMessage("Esta ação remove a conversa do histórico local do Nexus.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Excluir", (d, w) -> {
                    conversations.remove(chat);
                    if (chat.id.equals(activeChatId)) activeChatId = "";
                    saveData();
                    renderTab("history");
                }).show();
    }

    private void showModelMenu(ModelFile model) {
        String[] options = {"Selecionar", "Remover da biblioteca"};
        new AlertDialog.Builder(this).setTitle(model.name).setItems(options,
                (dialog, which) -> {
                    if (which == 0) {
                        selectedModelUri = model.uri;
                        saveData();
                        renderTab("models");
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Remover da biblioteca?")
                                .setMessage("O Nexus removerá somente o registro. O arquivo original no armazenamento não será apagado.")
                                .setNegativeButton("Cancelar", null)
                                .setPositiveButton("Remover", (d, w) -> {
                                    models.remove(model);
                                    if (selectedModelUri.equals(model.uri)) selectedModelUri = "";
                                    saveData();
                                    renderTab("models");
                                }).show();
                    }
                }).show();
    }

    // Local persistence

    private void loadData() {
        android.content.SharedPreferences prefs =
                getSharedPreferences(PREFS, MODE_PRIVATE);
        darkMode = prefs.getBoolean("dark_mode", true);
        selectedModelUri = prefs.getString("selected_model", "");
        try {
            JSONArray modelArray = new JSONArray(prefs.getString("models", "[]"));
            for (int i = 0; i < modelArray.length(); i++) {
                JSONObject obj = modelArray.getJSONObject(i);
                ModelFile model = new ModelFile();
                model.name = obj.optString("name", "modelo.gguf");
                model.uri = obj.optString("uri", "");
                if (!model.uri.isEmpty()) models.add(model);
            }

            JSONArray chatArray = new JSONArray(prefs.getString("chats", "[]"));
            for (int i = 0; i < chatArray.length(); i++) {
                JSONObject obj = chatArray.getJSONObject(i);
                Conversation chat = new Conversation();
                chat.id = obj.optString("id", String.valueOf(i));
                chat.title = obj.optString("title", "Conversa");
                JSONArray messages = obj.optJSONArray("messages");
                if (messages != null) {
                    for (int j = 0; j < messages.length(); j++) {
                        JSONObject m = messages.getJSONObject(j);
                        Message message = new Message();
                        message.role = m.optString("role", "assistant");
                        message.text = m.optString("text", "");
                        message.attachmentName = m.optString("attachmentName", "");
                        message.attachmentUri = m.optString("attachmentUri", "");
                        chat.messages.add(message);
                    }
                }
                conversations.add(chat);
            }
        } catch (JSONException ignored) {
            // Ignore corrupted preferences rather than crashing app startup.
        }
    }

    private void saveData() {
        JSONArray modelArray = new JSONArray();
        for (ModelFile model : models) {
            JSONObject obj = new JSONObject();
            try {
                obj.put("name", model.name);
                obj.put("uri", model.uri);
                modelArray.put(obj);
            } catch (JSONException ignored) { }
        }

        JSONArray chatArray = new JSONArray();
        for (Conversation chat : conversations) {
            JSONObject obj = new JSONObject();
            JSONArray messages = new JSONArray();
            try {
                obj.put("id", chat.id);
                obj.put("title", chat.title);
                for (Message message : chat.messages) {
                    JSONObject m = new JSONObject();
                    m.put("role", message.role);
                    m.put("text", message.text);
                    m.put("attachmentName", message.attachmentName);
                    m.put("attachmentUri", message.attachmentUri);
                    messages.put(m);
                }
                obj.put("messages", messages);
                chatArray.put(obj);
            } catch (JSONException ignored) { }
        }

        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean("dark_mode", darkMode)
                .putString("selected_model", selectedModelUri)
                .putString("models", modelArray.toString())
                .putString("chats", chatArray.toString())
                .apply();
    }

    // UI helpers

    private LinearLayout toolbar(String title, String subtitle, Runnable action) {
        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(9), dp(15), dp(9));

        TextView logo = label("✣", 25, accent(), true);
        logo.setGravity(Gravity.CENTER);
        bar.addView(logo, new LinearLayout.LayoutParams(dp(40), dp(42)));

        LinearLayout texts = vertical();
        texts.setGravity(Gravity.CENTER_VERTICAL);
        texts.addView(label(title, 16, fg(), true));
        space(texts, 2);
        texts.addView(label(subtitle, 11, muted(), false));
        bar.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        if (action != null) {
            TextView plus = label("＋", 23, fg(), false);
            plus.setGravity(Gravity.CENTER);
            plus.setBackground(round(surface(), stroke(), 14));
            bar.addView(plus, new LinearLayout.LayoutParams(dp(42), dp(42)));
            plus.setOnClickListener(v -> action.run());
        }
        return bar;
    }

    private LinearLayout sectionTitle(String title, String subtitle) {
        LinearLayout box = vertical();
        box.addView(label(title, 17, fg(), true));
        space(box, 3);
        box.addView(label(subtitle, 12, muted(), false));
        return box;
    }

    private TextView eyebrow(String value) {
        TextView view = label(value, 10, accent(), true);
        view.setLetterSpacing(0.08f);
        return view;
    }

    private void animateIn(View view, long delayMs) {
        if (view == null) return;
        view.setAlpha(0f);
        view.setTranslationY(dp(12));
        view.setScaleX(0.985f);
        view.setScaleY(0.985f);
        view.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(delayMs)
                .setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
    }

    private TextView actionButton(String value, boolean primary, Runnable action) {
        TextView button = label(value, 13,
                primary ? 0xFFFFFFFF : fg(), true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(14), dp(12), dp(14), dp(12));
        button.setBackground(round(primary ? accent() : surface(),
                primary ? accent() : stroke(), 14));
        button.setOnClickListener(v -> {
            v.animate().scaleX(0.98f).scaleY(0.98f).setDuration(65)
                    .withEndAction(() -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(100).start();
                        action.run();
                    }).start();
        });
        return button;
    }

    private LinearLayout card() {
        LinearLayout box = vertical();
        box.setPadding(dp(16), dp(15), dp(16), dp(15));
        box.setBackground(round(surface(), stroke(), 20));
        return box;
    }

    private LinearLayout vertical() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private LinearLayout horizontal() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        return box;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(
                bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, -2, 1f);
    }

    private void space(LinearLayout parent, int heightDp) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(heightDp)));
    }

    private void horizontalSpace(LinearLayout parent, int widthDp) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(dp(widthDp), 1));
    }

    private GradientDrawable round(int fill, int border, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        if (border != fill) drawable.setStroke(dp(1), border);
        return drawable;
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void updateSystemBars() {
        Window window = getWindow();
        if (window == null) return;
        window.setStatusBarColor(bg());
        window.setNavigationBarColor(navColor());
        window.getDecorView().setSystemUiVisibility(
                darkMode ? 0 : (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
    }

    private void hideKeyboard() {
        try {
            InputMethodManager manager = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            if (manager != null && getCurrentFocus() != null) {
                manager.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
            }
        } catch (Exception ignored) { }
    }

    private void copyText(String value) {
        ClipboardManager clipboard = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Nexus AI", value));
            toast("Texto copiado.");
        }
    }

    private void shareText(String value) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, value);
        startActivity(Intent.createChooser(intent, "Compartilhar resposta"));
    }

    private ModelFile selectedModel() {
        for (ModelFile model : models) {
            if (model.uri.equals(selectedModelUri)) return model;
        }
        return null;
    }

    private void toast(String value) {
        Toast.makeText(this, value, Toast.LENGTH_LONG).show();
    }

    // Palette

    private int bg() { return darkMode ? 0xFF101112 : 0xFFF6F7F8; }
    private int surface() { return darkMode ? 0xFF191C1E : 0xFFFFFFFF; }
    private int navColor() { return darkMode ? 0xFF151719 : 0xFFFFFFFF; }
    private int navSelected() { return darkMode ? 0xFF252B28 : 0xFFE9F4EE; }
    private int composerColor() { return darkMode ? 0xFF1B1F21 : 0xFFFFFFFF; }
    private int fg() { return darkMode ? 0xFFF1F3F2 : 0xFF18201C; }
    private int muted() { return darkMode ? 0xFFA0AAA5 : 0xFF68736D; }
    private int stroke() { return darkMode ? 0xFF303638 : 0xFFE1E6E3; }
    private int accent() { return darkMode ? 0xFF58C58B : 0xFF168653; }
    private int userBubble() { return darkMode ? 0xFF263C32 : 0xFFE4F4EA; }

    private static final class Conversation {
        String id = "";
        String title = "Nova conversa";
        final ArrayList<Message> messages = new ArrayList<>();
    }

    private static final class Message {
        String role = "assistant";
        String text = "";
        String attachmentName = "";
        String attachmentUri = "";
    }

    private static final class ModelFile {
        String name = "modelo.gguf";
        String uri = "";
    }
}
