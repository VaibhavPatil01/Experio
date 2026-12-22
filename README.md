# 🎓 Experio

Welcome to **Experio**, a next-generation, AI-driven community platform designed to revolutionize how students prepare for placements. 

Experio combines a collaborative repository of **real interview experiences** with **AI tools** that actively help you prepare: a chat assistant that answers from real experiences (**RAG** with **Google Gemini** and **Qdrant**) and a resume analyzer that benchmarks your resume against people who got the job.

## Purpose

Interview preparation resources are everywhere, but experiences from alumni and actionable, data-backed feedback on resumes are hard to find.

**Experio** bridges this gap with a collaborative repository of **real interview experiences** shared by peers, combined with **AI-driven tools** that actively assist in preparation.

Whether it's browsing interview posts by company and role, getting a resume graded against successful candidates, or practicing with a context-aware chat assistant, Experio gives every student **equal access to preparation resources** and builds placement readiness and confidence.

## Table of Contents

- [Project Overview](#project-overview)
- [Features](#features)
- [Architecture](#architecture)
- [Engineering Highlights](#engineering-highlights)
- [Tech Stack](#tech-stack)
- [Demo](#demo)
- [Future Improvements](#future-improvements)
- [Contributing](#contributing)
- [Screenshots](#screenshots)

## Project Overview

Experio goes beyond standard CRUD operations. It is a highly scalable, event-driven platform built on Java microservices, where the core community features (posting, commenting, sharing) are supercharged with AI capabilities.

The platform is designed to:
- **Democratize Interview Prep**: Provide free access to real interview experiences.
- **Provide Instant Feedback**: Use the RAG pipeline to give students instant, accurate, and non-hallucinated feedback on their resumes based on real past successful candidates.
- **Simulate Real Interviews**: Provide a context-aware AI chat assistant that acts as an interviewer for any given company and role.

Services communicate through Apache Kafka events, so heavy work like embedding synchronization and profile matching happens asynchronously in the background, while resume analyses run on a PostgreSQL-backed job queue with virtual threads. Real-time social updates and match notifications are pushed directly to the browser over WebSocket.

## Features

### Interview Experience Repository
- Detailed round-wise posts (DSA, core subjects, salary, result), searchable and filterable by company, role and technology.
- Votes, bookmarks, threaded comments, anonymous posting and **real-time notifications** over WebSocket.

### AI Interview Coach (RAG Chat)
- Answers grounded in real interview posts, with **verified citations** to the posts used.
- Streaming responses (SSE), long conversation memory, regenerate, stop, restore deleted chats, and a guest mode.

### AI Resume Analyzer
- Upload a PDF or DOCX, pick a target role and company, and get a structured score with improvement suggestions.
- Runs as a background job, with history, re-analyze and retry.

### Personalised Recommendations
- Semantic search, similar posts, a profile-based feed, and alerts when a new post matches your profile.

### Accounts & Security
- Email verification, password reset, **Google and GitHub sign-in**, profile picture and resume upload.
- Account deletion that erases your data from every service.

### Architecture

![Experio architecture: React frontend, API gateway, core, notification and AI services, Kafka, PostgreSQL, Qdrant and Gemini](client/src/assets/images/architecture/architecture-light.png#gh-light-mode-only)
![Experio architecture: React frontend, API gateway, core, notification and AI services, Kafka, PostgreSQL, Qdrant and Gemini](client/src/assets/images/architecture/architecture-dark.png#gh-dark-mode-only)


| Service | Responsibility |
|---|---|
| **api-gateway** | Single entry point: routing, CORS, rate limiting |
| **core-service** | Accounts, JWT auth, profiles, posts, comments, votes; publishes events |
| **ai-service** | Embeddings, semantic search, RAG chat, resume analysis, recommendations |
| **notification-service** | Turns events into notifications and pushes them live |

## Engineering Highlights

- **Reliable events:** transactional outbox, idempotent consumers and dead-letter topics, so events are never lost or applied twice.
- **Grounded AI:** retrieved posts are cited in answers, and every citation is validated against real posts before it reaches the user.
- **Background jobs:** resume analyses run on a PostgreSQL job queue (`SKIP LOCKED`, leases, fencing tokens) on virtual threads.
- **Security:** RS256 JWT with JWKS, rotating refresh tokens with reuse detection, OAuth2 with PKCE, per-route rate limiting.
- **Privacy:** deleting an account triggers an event that erases the user's data in every service.
- **Observability:** Prometheus metrics, Grafana dashboards, alerts, and distributed tracing across HTTP, the outbox and Kafka.
- **Delivery:** 320+ Testcontainers tests on real databases, path-filtered CI per service, multi-arch non-root Docker images.

## Tech Stack

### Frontend (React Ecosystem)
- **Core**: React 18, Vite
- **State Management**: Redux Toolkit (Global), TanStack React Query (Server-state caching)
- **Routing & Splitting**: React Router DOM with `Suspense` and `lazy()` for route-based code splitting
- **Styling & UI**: Tailwind CSS, Framer Motion (Micro-interactions), React Hot Toast
- **Rich Media**: Markdown/HTML Rendering
- **Real-Time**: Socket.IO Client

### Backend (Microservices & AI Infrastructure)
- **Java 21**: records, pattern matching and **virtual threads** for background jobs
- **Spring Boot 4** / **Spring Framework 7**: native **API versioning** (`/api/v1`) and RFC 9457 **ProblemDetail** errors
- **Spring Cloud Gateway**: single entry point with Redis-backed **rate limiting**
- **Spring Security**: RS256 **JWT** + **JWKS**, rotating refresh tokens, **OAuth2 with PKCE** (Google, GitHub)
- **PostgreSQL**: JPA (Hibernate) + JdbcClient, **Flyway**, full-text search (`tsvector`), `pg_trgm`, JSONB, a job queue with `SKIP LOCKED`
- **Apache Kafka** (KRaft): **transactional outbox**, idempotent consumers, dead-letter topics, **CloudEvents**
- **Redis**: rate limits and atomic **Lua-script** quotas
- **Server-Sent Events** for streaming answers, **WebSocket (STOMP)** for live notifications

### AI
- **Spring AI** + **Google Gemini**: embeddings, streaming chat and **schema-validated structured output**
- **Qdrant** vector database: semantic search, recommendations and **RAG** with verified citations

### DevOps & Testing
- **Docker** (multi-stage, non-root, **amd64 + arm64**), Docker Compose
- **GitHub Actions**: CI per service with path filters
- **JUnit 5** + **Testcontainers**: 320+ tests against real PostgreSQL, Kafka, Redis and Qdrant
- **Micrometer**, **Prometheus**, **Grafana**, **OpenTelemetry** + **Jaeger** distributed tracing

## Demo

Experience the platform live:    
[Live Demo](https://experio-beryl.vercel.app/)

## Future Improvements

This project is continuously evolving. Some planned features include:  

- **Downloadable Interview Guides**: Auto-compile company-specific interview guides based on community posts.
- **Mobile App**: React Native version for on-the-go preparation.
- **Leaderboard**: Gamification to reward the most helpful post authors.
- **Advanced Analytics**: Dashboard showing company hiring trends and frequency of specific technical questions.

## Screenshots

Here are some screenshots of the project in action:

### 1. **Homepage**:  
![Homepage](https://i.postimg.cc/yd09qM8j/Screenshot-2026-08-23-172639.png)  

### 2. **Profile Page**:  
![Profile Page](https://i.postimg.cc/Twnm8z3J/Screenshot-2026-08-23-172724.png)  

### 3. **Post List**:  
![Post List](https://i.postimg.cc/B62DWrnx/Screenshot-2026-08-23-172742.png)  

### 4. **Post Form**:  
![Post Form](https://i.postimg.cc/1tD6xk36/Screenshot-2026-08-23-172808.png)

### 5. **AI Resume Analyzer**:  
![AI Resume Analyzer](https://i.postimg.cc/1tD6xk3w/Screenshot-2026-08-23-174447.png)  

### 5. **AI Chat Assistant**:  
![AI Chat Assistant](https://i.postimg.cc/gJ3R9C2Z/Screenshot-2026-08-23-174527.png)  

### 6. **Users List**:  
![Users List](https://i.postimg.cc/fLYX4GRS/Screenshot-2026-08-23-180636.png)  

### 7. **Login Page**:  
![Login Page](https://i.postimg.cc/B62DWrn7/Screenshot-2026-08-23-172538.png)  


---

## Contributing
Contributions are welcome! 🎉  
Whether it's optimizing the RAG pipeline or enhancing the UI, feel free to fork the repo, create a feature branch, and submit a pull request.


## Contact 
If you have any questions or suggestions, feel free to reach out!  
**Developer**: Vaibhav Patil   
