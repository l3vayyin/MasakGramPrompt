package edu.utem.ftmk.llm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * PromptBuilder loads the system and user prompt template files for a
 * given prompt engineering technique, and substitutes the {{TRANSCRIPT}}
 * placeholder with the actual transcript text.
 *
 * File paths come from the prompt_technique table (system_prompt_file,
 * user_prompt_file columns), e.g. "prompts/zero_shot_system.txt" and
 * "prompts/zero_shot_user.txt".
 *
 * IMPORTANT: these paths are relative to the project's working directory.
 * When running from Eclipse, the working directory is normally the
 * project root (nutritional-llm-service/), so make sure the "prompts/"
 * folder exists directly inside nutritional-llm-service/.
 */
public class PromptBuilder {

    /** The placeholder text in user prompt templates that gets replaced
     *  with the actual transcript content. */
    private static final String TRANSCRIPT_PLACEHOLDER = "{{TRANSCRIPT}}";

    /**
     * Reads a text file from disk and returns its full contents as a
     * String.
     *
     * @param relativePath path to the file, relative to the project's
     *                      working directory (e.g. "prompts/zero_shot_system.txt")
     * @return the file's contents
     * @throws IOException if the file does not exist or cannot be read
     */
    public String loadFile(String relativePath) throws IOException {
        Path path = Path.of(relativePath);
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    /**
     * Builds the final user prompt by replacing the {{TRANSCRIPT}}
     * placeholder in the user prompt template with the actual transcript
     * text.
     *
     * @param userPromptTemplate the raw contents of the *_user.txt file
     * @param transcriptText     the transcript text for this reel
     * @return the user prompt ready to send to the LLM
     */
    public String buildUserPrompt(String userPromptTemplate, String transcriptText) {
        return userPromptTemplate.replace(TRANSCRIPT_PLACEHOLDER, transcriptText);
    }
}
