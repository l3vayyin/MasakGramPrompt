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
├── database/                  # MySQL scripts (create tables, seed data, metrics queries)
└── prompts/                   # System/user prompt templates per technique
transcription/                 # Source audio (.mp3) and transcript (.txt) files
```

## Tech stack

- Java 11, Maven
- LangChain4j 1.11 + Ollama (local LLMs)
- MySQL 8 (mysql-connector-j)
- Gson, Java Swing
- Originally developed in **Eclipse IDE**

## How to run

1. **Install:** JDK 11+, Maven, MySQL 8, and Ollama (then `ollama pull <model>` for the models you want to test).
2. **Database:** in MySQL, create the database and run the scripts:
   ```sql
   CREATE DATABASE masakgramprompt;
   USE masakgramprompt;
   SOURCE project/database/create_tables.sql;
   SOURCE project/database/seed_data.sql;
   ```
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
