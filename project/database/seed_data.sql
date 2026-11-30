-- =============================================================
-- MasakGramPrompt — Seed Data
-- Project : BITP 3123
-- Tables  : llm_model, prompt_technique
-- Version : 1.0
-- Date    : 2026-06-10
-- =============================================================


-- -------------------------------------------------------------
-- TABLE: llm_model
-- -------------------------------------------------------------

INSERT INTO llm_model (model_name, model_tag, provider, description) VALUES
(
    'Llama 3.1 8B Instruct',
    'llama3.1:8b',
    'Meta',
    'Meta Llama 3.1 8B instruction-tuned model. Selected for its strong multilingual comprehension and instruction-following capability, suitable for extracting structured nutritional data from EN-MS code-switched cooking transcripts.'
),
(
    'Mistral 7B Instruct',
    'mistral:7b',
    'Mistral AI',
    'Mistral AI 7B instruction-tuned model. Selected for its efficient inference performance and competitive benchmark scores among open-weight models, used to evaluate prompt engineering techniques on culinary nutritional extraction tasks.'
),
(
    'Qwen 2.5 7B Instruct',
    'qwen2.5:7b',
    'Alibaba',
    'Alibaba Qwen 2.5 7B instruction-tuned model. Selected for its strong multilingual capabilities including Malay and English, making it well-suited for code-switched gastronomy transcript analysis in the MasakGramPrompt study.'
),
(
    'OpenBioLLM 8B',
    'koesn/llama3-openbiollm-8b',
    'Saama AI',
    'Saama AI OpenBioLLM 8B model fine-tuned on biomedical and clinical data. Selected to evaluate whether domain-specific biomedical pretraining improves nutritional information extraction accuracy compared to general-purpose instruction-tuned models.'
);


-- -------------------------------------------------------------
-- TABLE: prompt_technique
-- -------------------------------------------------------------

INSERT INTO prompt_technique (technique_name, system_prompt_file, user_prompt_file, prompt_version, description) VALUES
(
    'zero-shot',
    'prompts/zero_shot_system.txt',
    'prompts/zero_shot_user.txt',
    '1.0',
    'Zero-shot prompting provides the model with task instructions and output format requirements only, without any examples. The model relies entirely on its pretrained knowledge to extract nutritional information from EN-MS code-switched cooking transcripts.'
),
(
    'few-shot',
    'prompts/few_shot_system.txt',
    'prompts/few_shot_user.txt',
    '1.0',
    'Few-shot prompting supplies the model with a small number of annotated input-output examples before the target transcript. This guides the model toward the expected JSON output structure and handling of informal Malay culinary expressions.'
),
(
    'chain-of-thought',
    'prompts/chain_of_thought_system.txt',
    'prompts/chain_of_thought_user.txt',
    '1.0',
    'Chain-of-thought prompting instructs the model to reason step-by-step before producing the final JSON output. This encourages explicit intermediate reasoning over ingredient identification, quantity interpretation, and language tagging in code-switched text.'
),
(
    'structured-output',
    'prompts/structured_output_system.txt',
    'prompts/structured_output_user.txt',
    '1.0',
    'Structured-output prompting enforces a strict JSON schema in the prompt instructions, constraining the model response to a predefined format. This reduces hallucination risk and improves consistency of the extracted nutritional fields across all four LLMs.'
);
