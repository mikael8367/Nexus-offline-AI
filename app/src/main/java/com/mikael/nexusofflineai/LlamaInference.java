package com.mikael.nexusofflineai;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Serialized access to the native llama.cpp engine.
 *
 * The SAF descriptor is kept open for as long as the model is loaded because
 * native-lib.cpp opens /proc/self/fd/<fd> and llama.cpp may mmap that file.
 */
public final class LlamaInference {
    public static final int DEFAULT_CONTEXT_SIZE = 1024;
    public static final int DEFAULT_THREADS = 3;
    public static final int DEFAULT_MAX_TOKENS = 256;

    private static final boolean LIBRARY_AVAILABLE;
    private static ParcelFileDescriptor loadedDescriptor;
    private static String loadedUri = "";
    private static String loadedStatus = "Nenhum modelo carregado.";

    static {
        boolean available;
        try {
            System.loadLibrary("nexus_inference");
            available = true;
        } catch (UnsatisfiedLinkError error) {
            available = false;
        }
        LIBRARY_AVAILABLE = available;
    }

    private LlamaInference() { }

    public static boolean isAvailable() {
        return LIBRARY_AVAILABLE;
    }

    public static synchronized boolean isLoaded(String uri) {
        return LIBRARY_AVAILABLE && uri != null && uri.equals(loadedUri)
                && nativeIsLoaded();
    }

    public static synchronized String status() {
        if (!LIBRARY_AVAILABLE) {
            return "Biblioteca nativa indisponível. A compilação ARM64 precisa ser concluída.";
        }
        return loadedStatus;
    }

    public static synchronized String load(Context context, String modelUri) throws Exception {
        if (!LIBRARY_AVAILABLE) {
            throw new IllegalStateException("O motor nativo do Nexus não está disponível neste build.");
        }
        if (modelUri == null || modelUri.trim().isEmpty()) {
            throw new IllegalArgumentException("Selecione um arquivo GGUF.");
        }
        if (modelUri.equals(loadedUri) && nativeIsLoaded()) {
            return loadedStatus;
        }

        unloadLocked();

        ParcelFileDescriptor candidate = null;
        try {
            Uri uri = Uri.parse(modelUri);
            candidate = context.getApplicationContext()
                    .getContentResolver().openFileDescriptor(uri, "r");
            if (candidate == null) {
                throw new FileNotFoundException("O Android não abriu o documento selecionado.");
            }
            long size = candidate.getStatSize();
            if (size == 0) {
                throw new IOException("O arquivo GGUF está vazio ou não pode ser lido.");
            }

            String info = nativeLoadModel(
                    candidate.getFd(), DEFAULT_CONTEXT_SIZE, DEFAULT_THREADS);
            loadedDescriptor = candidate;
            loadedUri = modelUri;
            loadedStatus = info == null || info.trim().isEmpty()
                    ? "Modelo GGUF carregado." : info;
            candidate = null;
            return loadedStatus;
        } finally {
            if (candidate != null) {
                try {
                    candidate.close();
                } catch (IOException ignored) { }
            }
        }
    }

    public static synchronized String generate(
            Context context,
            String modelUri,
            String[] roles,
            String[] contents,
            String systemPrompt,
            int maxTokens) throws Exception {
        load(context, modelUri);
        if (!nativeIsLoaded()) {
            throw new IllegalStateException("O modelo local não permaneceu carregado.");
        }
        return nativeGenerate(roles, contents, systemPrompt,
                Math.max(16, Math.min(384, maxTokens)));
    }

    public static synchronized void unload() {
        unloadLocked();
    }

    private static void unloadLocked() {
        if (LIBRARY_AVAILABLE) {
            try {
                nativeUnloadModel();
            } catch (UnsatisfiedLinkError ignored) { }
        }
        if (loadedDescriptor != null) {
            try {
                loadedDescriptor.close();
            } catch (IOException ignored) { }
            loadedDescriptor = null;
        }
        loadedUri = "";
        loadedStatus = "Nenhum modelo carregado.";
    }

    public static void cancel() {
        if (LIBRARY_AVAILABLE) nativeCancel();
    }

    private static native String nativeLoadModel(
            int fileDescriptor, int contextSize, int threads);
    private static native String nativeGenerate(
            String[] roles, String[] contents, String systemPrompt, int maxTokens);
    private static native void nativeUnloadModel();
    private static native void nativeCancel();
    private static native boolean nativeIsLoaded();
}
