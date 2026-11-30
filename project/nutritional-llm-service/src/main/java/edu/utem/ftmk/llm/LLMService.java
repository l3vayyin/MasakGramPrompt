package edu.utem.ftmk.llm;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

public class LLMService {
    private static final String OLLAMA_BASE_URL = "http://localhost:11434";

    // ✅ 5 Models strictly defined as per MEMO 01 - tags must match exactly
    // what was used in "ollama pull ..." (case-sensitive).
    public static final String LLAMA   = "llama3.2:3b";
    public static final String PHI     = "phi4-mini";
    public static final String QWEN    = "qwen2.5:3b";
    public static final String SEALION = "aisingapore/Gemma-SEA-LION-v4-4B-VL:latest";
    public static final String MEDGEMMA = "medgemma:4b";

    // ✅ Cache one ChatModel instance per model name instead of rebuilding
    //    a new HTTP client on every single experiment call.
    private final ConcurrentHashMap<String, ChatModel> modelCache = new ConcurrentHashMap<>();

    public ChatModel buildModel(String modelName) {
        return modelCache.computeIfAbsent(modelName, name ->
            OllamaChatModel.builder()
                .baseUrl(OLLAMA_BASE_URL)
                .modelName(name)
                .timeout(Duration.ofMinutes(5)) // ✅ Reduced from 10 min - failed
                .maxRetries(0)          // ← add this line                                //    requests now bail out faster
                                                //    instead of blocking threads
                                                //    for up to 10 min each.
                .numPredict(8192) // ✅ Max OUTPUT tokens - prevents the response
                                  //    itself from being cut short.
                .numCtx(8192)     // ✅ CRITICAL: Max TOTAL context window
                                  //    (prompt + response combined). Without
                                  //    raising this too, a long system+user
                                  //    prompt (structured-output technique
                                  //    especially) can fill the context window
                                  //    on its own, silently truncating the
                                  //    response mid-JSON even though numPredict
                                  //    allows more tokens. Confirmed in real
                                  //    data: several raw_json_output values cut
                                  //    off mid-string with no closing braces.
                .build()
        );
    }

    public String promptWithSystem(String modelName, String systemPrompt, String userPrompt) {
        ChatModel model = buildModel(modelName);
        String combinedPrompt = systemPrompt + "\n\n" + userPrompt;
        return model.chat(combinedPrompt);
    }

    public String prompt(String modelName, String userPrompt) {
        ChatModel model = buildModel(modelName);
        return model.chat(userPrompt);
    }
}