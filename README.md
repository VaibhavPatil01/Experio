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

## Architecture

```mermaid
flowchart LR
    U[React Frontend] --> GW[API Gateway]
    GW --> CORE[core-service]
    GW --> AI[ai-service]
    GW --> NOTIF[notification-service]
    CORE --> PG1[(PostgreSQL)]
    AI --> PG2[(PostgreSQL)]
    NOTIF --> PG3[(PostgreSQL)]
    CORE -- events --> K{{Kafka}}
    K --> AI
    K --> NOTIF
    AI --> Q[(Qdrant)]
    AI --> G[Gemini]
    NOTIF -. live push .-> U
```

## Tech Stack

### Frontend (React Ecosystem)
- **Core**: React 18, Vite
- **State Management**: Redux Toolkit (Global), TanStack React Query (Server-state caching)
- **Routing & Splitting**: React Router DOM with `Suspense` and `lazy()` for route-based code splitting
- **Styling & UI**: Tailwind CSS, Framer Motion (Micro-interactions), React Hot Toast
- **Rich Media**: Markdown/HTML Rendering
- **Real-Time**: Socket.IO Client

### Backend (Node & AI Infrastructure)
- **Core**: Node.js, Express.js
- **Database**: MongoDB + Mongoose (Document Store)
- **Vector DB**: Qdrant (Semantic Search & RAG)
- **Message Queue**: BullMQ + Redis (Asynchronous Job Processing)
- **AI Models**: Google GenAI SDK (Gemini 3.5 Flash & Text Embeddings)
- **Authentication**: JWT, Passport.js (OAuth 2.0)
- **Cloud Media**: Cloudinary + Multer
- **Real-Time**: Socket.IO + Redis Adapter (Scalable WebSockets)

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
