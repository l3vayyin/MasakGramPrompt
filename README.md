# MasakGramPrompt – Nutritional LLM Analysis System

Group 2 project for **BITP 3123 Distributed Application Development** (UTeM, FTMK).

A Java client–server system that sends cooking-video transcripts to local LLMs (via [Ollama](https://ollama.com)) using different prompting techniques — zero-shot, few-shot, chain-of-thought and structured output — and compares the nutritional estimates against ground-truth data stored in MySQL.

## Project structure

```
project/
├── nutritional-llm-service/   # Java (Maven) source code
│   ├── pom.xml
│   └── src/main/java/edu/utem/ftmk/
│       ├── server/            # TCP server (AppServer) + request handlers
│       ├── client/            # Swing dashboard (DashboardGUI)
│       ├── llm/               # Ollama/LangChain4j service, prompt builder, DB connection
│       ├── db/                # Repository for experiment results
│       ├── model/             # Data classes
│       ├── protocol/          # JSON request/response over sockets
│       └── util/
├── database/                  # masakgramprompt.sql (full database export) + older scripts and metrics queries
└── prompts/                   # System/user prompt templates per technique
transcription/                 # Source audio (.mp3) and transcript (.txt) files
metric_evaluation/             # 10 evaluation CSV layers exported from the dashboard + evaluate.py
```

## Tech stack

- Java 11, Maven
- LangChain4j 1.11 + Ollama (local LLMs)
- MySQL 8 (mysql-connector-j)
- Gson, Java Swing
- Originally developed in **Eclipse IDE**

## How to run

1. **Install:** JDK 11+, Maven, MySQL 8, and Ollama (then `ollama pull <model>` for the models you want to test).
2. **Database:** create an empty database called `masakgramprompt`, then import the full export
   `project/database/masakgramprompt.sql` (for example in phpMyAdmin: select the database → **Import**).
   This file has the complete, up-to-date tables plus all project data: 50 reels and transcripts,
   ground truth, and the results of all 1,000 experiments.

   > The older `create_tables.sql` and `seed_data.sql` scripts are kept for reference only. They are
   > missing some columns the final code uses (for example `is_hallucinated` and `language_tag`).
3. **Configure:** set your MySQL username/password in
   `project/nutritional-llm-service/src/main/java/edu/utem/ftmk/llm/DatabaseConnection.java`.
4. **Open the project:** in Eclipse use *File → Import → Existing Maven Projects* and pick `project/nutritional-llm-service`
   (IntelliJ IDEA and VS Code can also open the `pom.xml` directly).
5. **Run** (in this order):
   - `edu.utem.ftmk.server.AppServer` — starts the server on port 5000
   - `edu.utem.ftmk.client.DashboardGUI` — opens the dashboard

   Optional checks: `DatabaseConnectionTest` and `LLMServiceTest` in the `llm` package.

## Contributors

Group 2 — Aiman, Ain, Azim, Azlyn, Wahida
