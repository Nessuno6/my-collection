# My Collection

A Samsung One UI 9.5 **My Collection** Android app built on top of **System Intelligence** (`com.nessuno6.systemintelligence`) and user-provided **Gemini API keys**.

## Features
- **One UI 9.5 Design System**: Full-bleed edge-to-edge UI, floating glass bottom navigation capsule with semantic icon micro-animations, collapsing hero header, top-right glass action pill, progressive Haze edge veils, vibrant purple-pink-orange capture ripple animation, true-black dark mode, and full adaptive layouts for phones, landscape, split-screen, foldables, tablets, and DeX (API 37 resizable).
- **Capture Anything**:
  - System Share Sheet (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`) for screenshots, photos, URLs, text snippets, audio, and PDFs (preserving source app & URL metadata).
  - Quick Capture sheet, Quick Settings Tile, and App Shortcuts (Voice Memo, Quick Note, Private Collection).
  - In-app **Voice Memo** recorder with live amplitude waveform and playback.
  - One-tap & automatic **Screenshot Sync** from **System Intelligence**.
- **Gemini Multimodal AI Engine (Multi-Key Encrypted Vault)**:
  - Stores one or multiple Gemini API keys encrypted at rest with **Android Keystore AES-256-GCM**.
  - Automatic round-robin and quota/error failover rotation across multiple enabled API keys.
  - Multimodal analysis of screenshots, photos, voice recordings, web links, and notes: auto-title, summary, OCR/transcript, tags, smart collection assignment, and clickable **Contextual Actions** (Add to Calendar, Open Link, Open Maps, Call, Email, Copy Code).
  - **AI Collection Summaries** synthesizing all items in a collection.
  - **Ask AI & Hybrid Search**: Natural-language RAG over your local My Collection SQLite FTS5 index + live semantic NPU search results from **System Intelligence**.
- **Private Collection & Recycle Bin**:
  - Biometric/PIN-locked **Private Collection** vault with `FLAG_SECURE` screen protection.
  - 30-day **Recycle Bin** with instant restore and permanent delete.
- **In-App GitHub Auto-Updates**:
  - Checks `Nessuno6/my-collection` GitHub Releases every 24 hours via `WorkManager` (plus manual check in Settings), notifies on new releases, and downloads & installs the APK via `FileProvider`.
