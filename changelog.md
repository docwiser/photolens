# Changelog - PhotoLens

All notable changes to this project will be documented in this file.

## [1.0.0] - 2026-04-14

### Initial Release
- **Core AI Integration**: Implemented on-device Large Language Model (LLM) support using Google AI Edge LiteRT-LM (Gemma-2B-it).
- **Photo Analysis**: Automated generation of natural language descriptions and categories for local photos.
- **Interactive Ask Mode**: Added a chat-like interface to query photos with specific questions, supporting streaming AI responses.
- **Model Management**: Built a dedicated model downloader and configuration system to manage the ~1.5GB AI model file.
- **Accessibility Foundation**: Optimized UI for TalkBack users with comprehensive content descriptions and semantic labeling.
- **Voice-to-Text**: Integrated speech recognition for hands-free querying in the "Ask" screen.
- **Privacy Engine**: Engineered a 100% local processing pipeline where no image data or text queries leave the device.
- **Navigation & UI**: 
    - Home screen with categorized photo gallery.
    - Detailed photo view with AI analysis display.
    - Settings for AI backend (CPU/GPU) and temperature controls.
    - Help, Support, and About screens with Markdown support.
- **Persistence**: Implemented Room database for photo metadata and DataStore for user preferences.
