# personal-website

Personal website of Ronald Nguyen at https://ronald-nguyen.de. The page lists his GitHub **projects** and a **Demos** section (see [Demos](#demos)). One of the demos is an **"Ask my projects" assistant** (`/demos/ask-projects/`). The assistant uses retrieval-augmented generation (RAG): it answers questions about what his GitHub projects do, which languages, libraries and tools they use, how they are structured and what changed recently, with numbered citations. The CV is deliberately not part of its knowledge.

- **Frontend:** React 19, TypeScript, Vite, Tailwind CSS 4 and shadcn/ui (Base UI), served by Nginx.
- **Backend:** Jakarta EE 10 on Java 21 (JAX-RS, CDI, JSON-B, JPA with Hibernate 6), running on Open Liberty.
- **Database:** PostgreSQL 16 with `pgvector`.
- **LLM:** Mistral (`ministral-14b`, falling back to `ministral-8b` and `ministral-3b`) writes the answers. It receives the overview and technology profile of every project plus the README, structure and commit passages that local retrieval ranks highest, and must cite them. Without a `MISTRAL_API_KEY`, or when the usage limits are reached, the assistant falls back to a fully local extractive answer.

## Quick start

Requirements: Docker with Docker Compose v2.

```bash
echo "MISTRAL_API_KEY=your-key" > .env   # optional – without it, answers are extractive
docker compose up --build
```

| URL | What |
| --- | --- |
| http://localhost:3000 | Website (projects and demos) |
| http://localhost:3000/demos/ask-projects/ | The "Ask my projects" assistant |
| http://localhost:3000/datenschutz | Privacy policy |
| http://localhost:3000/api/status | Backend status (knowledge base size, last GitHub sync) |
| http://localhost:9080/health/ready | MicroProfile readiness check |

On the first start, the following happens in order:
1. Postgres runs `db/init.sql`, which enables `vector` and creates the tables.
2. The backend removes any CV chunks left over from older versions and builds the embeddings.
3. The backend fetches the GitHub repositories and indexes everything it learns about each project (see below).
4. The frontend starts once the backend reports *ready*.

The first build takes a few minutes, because Maven, npm and the Liberty features are downloaded.

## Demos

The **Demos** section of the page links to four demos (CoupleBubble offers a 2D and a 3D version), all served by the same Nginx:

| Demo | Path | Source |
| --- | --- | --- |
| Ask my projects | `/demos/ask-projects/` | React page of this repo (`AskProjectsPage`), answers via `/api/chat` |
| XR-Meeting | `/demos/xr-meeting/` | Unity WebGL build, too large for Git; build steps in [`demos/README.md`](demos/README.md) |
| Pokédex | `/demos/pokedex/` | Angular app, built in `frontend/Dockerfile` from a pinned commit of `Pokedex-Angular` |
| CoupleBubble | `/demos/couplebubble/` (2D), `/demos/couplebubble3d/` (3D) | Static mockups from a pinned commit of `CoupleBubble`; the site lists both under one entry that expands to a choice |

### Keeping the demos up to date

Pokédex and CoupleBubble are built from a **pinned commit** of their own repository (`POKEDEX_REF` / `COUPLEBUBBLE_REF` in `frontend/Dockerfile`), so a broken demo commit can never break the site on its own. The pin follows the demo automatically:

1. A push to the demo repository runs a small workflow ([`demos/notify-portfolio.example.yml`](demos/notify-portfolio.example.yml)) that sends a `demo-updated` event to this repository.
2. The `Deploy` workflow pins that commit with `demos/bump-ref.sh`, commits the change to `main` and deploys as usual.

One-time setup per demo repository: copy the example workflow to `.github/workflows/notify-portfolio.yml`, set `DEMO` (`pokedex` or `couplebubble`) and add a secret `PORTFOLIO_DISPATCH_TOKEN`, a fine-grained token limited to this repository with *Contents: Read and write*. To pin a commit by hand: `bash demos/bump-ref.sh pokedex <40-character hash>`, then commit and push.

To add a demo, add an entry to `frontend/src/components/Demos.tsx` and a `location` to `frontend/nginx.conf`. The project list shows these links as the repository's live demo via `GITHUB_DEMO_OVERRIDES`. The third-party demos get a small link to the privacy policy, injected by Nginx.

## Architecture

```
 Browser ──► frontend (Nginx :80, published as :3000)
               ├── /                      static React build (also serves /demos/ask-projects/ and /datenschutz)
               ├── /demos/pokedex/        Angular app, built from a pinned commit of the Pokedex-Angular repo
               ├── /demos/couplebubble/   static mockup, taken from a pinned commit of the CoupleBubble repo
               ├── /demos/xr-meeting/     Unity WebGL build (built by hand) or a placeholder page
               └── /api/*  ──► backend (Open Liberty :9080)
                                 ├── GET  /api/projects   GitHub repos (cached in Postgres, refreshed every 6h)
                                 ├── POST /api/chat       RAG: pgvector search → context → Mistral answer with citations
                                 ├── GET  /api/profile    profile and CV data (content/profile.json)
                                 ├── GET  /api/status
                                 └── /health/{live,ready}
                                        │
                                        ▼
                                 db (pgvector/pgvector:pg16, volume pgdata)
                                   knowledge_chunk(content, embedding vector, …)
                                   github_repo(…cached repositories + READMEs…)
                                        ▲
                     api.github.com ────┘  (users/Ronald-Nguyen/repos?sort=updated&per_page=10)
```

### How the RAG pipeline works

1. **Knowledge base.**
   - Only GitHub projects are indexed, never the CV. For every repository the backend writes self-contained prose chunks:
     - an **overview** (description, main language, topics, creation and last push date, license, live demo, stars),
     - up to 12 cleaned **README** passages (the first 40,000 characters),
     - the **technologies**: language shares from `/languages`, dependencies read from `package.json`, `pom.xml`, Gradle, `requirements.txt`, `go.mod` and `*.csproj`, and tooling found in the file tree (Docker, CI, tests, Vite, …),
     - the **structure**: file count, top-level folders and files, most common file types,
     - the **recent activity**: the latest commit messages and dates.
   - A repository that was not pushed to since the last run keeps its README and extra facts, so the refresh stays within GitHub's rate limit (60 requests per hour without a token; set `GITHUB_TOKEN` for 5,000).
   - Chunks are upserted by content hash, and chunks that no longer exist are deleted.
2. **Embeddings.**
   - Each chunk becomes a TF-IDF vector over word unigrams and bigrams.
   - The tokenizer understands terms like `C#`, `C++`, `ASP.NET` and `full-stack`, and filters English and German stopwords.
   - Every vocabulary term gets its own dimension, so there are no hash collisions. Vectors are L2-normalised and stored in the `vector` column.
   - When the corpus changes, all chunks are re-embedded, which takes milliseconds.
3. **Retrieval.**
   - The question is tokenized and expanded with related terms. For example, *library* expands to *dependencies*, *recent* to *latest commit* and *C#* to *.NET, ASP.NET*.
   - pgvector then ranks chunks by cosine distance: `ORDER BY embedding <=> CAST(? AS vector)`.
4. **Generated answer (Mistral).**
   - Every question is sent to Mistral together with the overview and technology profile of every project and up to 8 matching passages (README, structure, activity), as numbered sources.
   - The model may combine, summarise and calculate, but only from the sources, and must cite them as `[n]`. Off-topic requests (code, essays, questions about his CV or private life, …) are declined.
   - The answer is validated server-side: foreign links and Markdown are stripped, long answers without citations are rejected, and citations are renumbered to the sources actually used.
5. **Fallback (no LLM).**
   - The most relevant sentences of the top chunks are extracted, grouped per source and tagged with `[n]` citations.
   - The response then carries a `notice` explaining why the AI did not answer.

### Abuse protection

- The API key lives only in `.env` (ignored by Git and Docker) and is never sent to the browser or logged.
- Server-side limits: calls per minute per model, calls and tokens per day, calls per visitor per hour, at most 3 concurrent calls; identical questions are cached for 6 hours.
- The backend port is bound to `127.0.0.1`, so visitor IPs (`X-Forwarded-For`) can only come from the Nginx proxy.

## API

```bash
curl -X POST http://localhost:3000/api/chat \
     -H 'Content-Type: application/json' \
     -d '{"question":"Which of Ronald'\''s projects use Angular?"}'
```

```json
{
  "answer": "Here's what I found in Ronald's GitHub projects:\n\n… [1]\n\n… [2]",
  "found": true,
  "generated": true,
  "notice": null,
  "sources": [
    { "index": 1, "section": "Projects", "title": "GitHub project: Pokedex-Angular (technologies)", "snippet": "…", "score": 0.27 }
  ]
}
```

- `GET /api/projects` returns `[{ id, name, description, url, homepage, language, stars, forks, topics, fork, pushedAt }]`. Fields that are `null` are omitted.
- Errors are always JSON: `{ "status": 400, "error": "…" }`.
- Questions are limited to 500 characters. The chat is rate-limited per client (`CHAT_RATE_LIMIT_PER_MINUTE`, default 20).

**Which repositories are shown:** the 10 most recently updated public repos. A fork is only included if it has at least 3 stars, or has commits pushed more than a day after it was forked.

## Configuration (`.env`)

| Variable | Default | Purpose |
| --- | --- | --- |
| `DB_NAME` / `DB_USER` / `DB_PASSWORD` | `portfolio` | PostgreSQL credentials |
| `GITHUB_USERNAME` | `Ronald-Nguyen` | Whose repositories to show |
| `GITHUB_TOKEN` | *(empty)* | Optional token; raises the GitHub rate limit (60 → 5000 req/h) |
| `GITHUB_REPO_LIMIT` | `10` | Number of repositories fetched |
| `GITHUB_EXCLUDE_REPOS` | `Ronald-Nguyen` | Comma-separated repository names that are never shown or indexed |
| `GITHUB_DEMO_OVERRIDES` | `Pokedex-Angular=/demos/pokedex/,CoupleBubble=/demos/couplebubble/` | `name=url` pairs that replace a repository's live demo link (for demos hosted on this site) |
| `GITHUB_REFRESH_HOURS` | `6` | Refresh interval |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000` | Origins allowed to call the API directly |
| `CHAT_RATE_LIMIT_PER_MINUTE` | `20` | Chat requests per client per minute |
| `MISTRAL_API_KEY` | *(empty)* | Enables LLM answers; never commit it |
| `MISTRAL_MODELS` | `ministral-14b-latest,ministral-8b-latest,ministral-3b-latest` | Models in order of preference |
| `LLM_REQUESTS_PER_MINUTE` | `2` | Per model, all visitors together |
| `LLM_REQUESTS_PER_DAY` / `LLM_TOKENS_PER_DAY` | `300` / `1500000` | Daily caps |
| `LLM_REQUESTS_PER_CLIENT_HOUR` | `15` | Per visitor |
| `FRONTEND_PORT` / `BACKEND_PORT` | `3000` / `9080` | Host ports |

## Profile data

`content/profile.json` holds the name, links and email shown on the page and in the privacy policy, plus the full CV, which only `GET /api/profile` serves. The assistant never reads it. After editing, rebuild with `docker compose up --build`.

The assistant's knowledge comes only from GitHub: the backend detects changed chunks by their hash and re-indexes automatically after every sync.

## Deployment

The site runs in Docker on Ronald's Windows laptop, behind a Cloudflare Tunnel. Every push to `main` triggers the GitHub Actions workflow `.github/workflows/deploy.yml`: it copies the repository to the laptop over SSH (through Tailscale), runs `site.ps1 up` (`docker compose up --build -d`) and then waits until `https://ronald-nguyen.de/api/status` answers. The laptop keeps its own `.env` with the secrets (such as `MISTRAL_API_KEY`); it is never overwritten. `LAPTOP.md` describes the laptop setup in German. The XR-Meeting build lives only on the laptop and survives deploys.

## Local development without Docker

```bash
# 1. Database
docker compose up db          # (uncomment the db "ports" mapping in docker-compose.yml)

# 2. Backend – Java 21 + Maven; hot reload on http://localhost:9080
cd backend
mvn liberty:dev               # DB_HOST/DB_PORT/... env vars override the defaults in server.xml

# 3. Frontend – Node 20; http://localhost:5173, proxies /api to :9080
cd frontend
npm install
npm run dev
```

Run the backend tests with `cd backend && mvn test`. `RagPipelineTest` runs the whole retrieval and answer pipeline on sample projects built by the same code that indexes the real repositories, without a database.

## Project layout

```
content/profile.json      name, links, email and CV data (not used by the assistant)
db/init.sql               pgvector extension + schema
backend/                  Jakarta EE 10 / Open Liberty (pom.xml, server.xml, persistence.xml, Java sources)
frontend/                 React + Vite + Tailwind + shadcn/ui, nginx.conf
demos/                    XR-Meeting build scripts and placeholder (see demos/README.md)
docker-compose.yml        db + backend + frontend with healthchecks and a persistent volume
.github/workflows/        deploy.yml: deploy to the laptop on every push to main
site.ps1, LAPTOP.md       helper script and notes for the laptop
```

## Operations

- **Reset everything**, including the database volume, with `docker compose down -v`.
- **Logs:** `docker compose logs -f backend`
- **Inspect the knowledge base:** `docker compose exec db psql -U portfolio -c "select section, title from knowledge_chunk order by id;"`
