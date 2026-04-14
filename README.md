# PhotoLens: Accessible AI-Powered Photo Gallery

PhotoLens is an innovative, accessibility-first Android photo gallery designed specifically for individuals who are blind or have low vision. By leveraging cutting-edge, on-device Large Language Models (LLM), PhotoLens empowers users to explore their visual memories independently, privately, and with confidence.

## 🌟 Mission

Everyone deserves to experience their photos. For users with visual impairments, digital photos can often be "black boxes"—inaccessible without external assistance. PhotoLens breaks these barriers by providing natural language descriptions and interactive "Ask" capabilities, all while ensuring that your most private moments never leave your device.

---

## ✨ Key Features

### 🧠 On-Device AI Analysis
Using **LiteRT-LM (formerly TFLite)**, PhotoLens analyzes your images locally. 
- **Natural Language Descriptions**: Get concise, meaningful descriptions of what's happening in your photos.
- **Smart Categorization**: Automatically groups photos into categories like *Nature, People, Food, Documents, Travel,* and more.
- **Zero Latency/Zero Cloud**: No internet connection is required for image analysis, and your photos are never uploaded to a server.

### 💬 Interactive Photo "Ask"
Have a specific question about a photo? Use the **Ask** feature to query the image.
- *"What color is the shirt I'm wearing?"*
- *"Is there any text on this document?"*
- *"Where was this taken?"* (based on visual cues)
- **Voice-to-Text**: Integrated voice input makes it easy to ask questions without typing.

### ♿ Accessibility-First Design
Accessibility isn't a feature; it's the foundation.
- **TalkBack Optimized**: Every UI element is rigorously labeled and tested with Android's screen reader.
- **High Contrast UI**: Clean, high-contrast layouts for better visibility.
- **Predictable Navigation**: Consistent patterns that follow WCAG guidelines.
- **Independent Onboarding**: Guided model download and configuration process designed for screen reader users.

### 🔒 Privacy by Design
- **100% Local**: All AI inference happens on your CPU or GPU.
- **No Tracking**: No telemetry, no analytics, no data collection.
- **Permission Mindful**: Requests only the minimum necessary permissions (Media/Camera).

---

## 🛠️ Technical Stack

- **Language**: [Kotlin](https://kotlinlang.org/)
- **UI Framework**: [Jetpack Compose](https://developer.android.com/compose)
- **Architecture**: MVVM (Model-View-ViewModel) with Repository pattern.
- **Dependency Injection**: [Hilt](https://developer.android.com/training/dependency-injection/hilt-android)
- **Local Database**: [Room](https://developer.android.com/training/data-storage/room)
- **Preferences**: [DataStore](https://developer.android.com/topic/libraries/architecture/datastore)
- **AI Engine**: [Google AI Edge - LiteRT-LM](https://ai.google.dev/edge/litert)
- **Image Loading**: [Coil](https://coil-kt.github.io/coil/)
- **Network**: [OkHttp](https://square.github.io/okhttp/) (Used exclusively for the initial model download).

---

## 📱 Project Structure

- `com.photolens.data`:
    - `local`: Manages the Room database, DataStore, and the `LiteRtLmManager` for AI inference.
    - `model`: Data classes for photos, categories, and AI responses.
    - `repository`: Single source of truth for photo and model data.
- `com.photolens.ui`:
    - `screens`: UI implementations for Home, Photo Detail, Ask (Chat), Settings, and Model Configuration.
    - `components`: Reusable UI elements like Markdown renderers.
    - `theme`: Material 3 color schemes and typography.
- `com.photolens.util`: Utilities for voice-to-text, file handling, and permissions.

---

## 🚀 Getting Started

### Prerequisites
- Android Studio Ladybug (or newer)
- Android SDK 35
- A device with at least 4GB of RAM (8GB recommended for smoother AI performance)
- Internet connection (only for the initial 2.5 GB model download)

### Build & Run
1. Clone the repository:
   ```bash
   git clone https://github.com/yourusername/photolens.git
   ```
2. Open the project in Android Studio.
3. Sync Gradle and build the app.
4. Run the app on your physical device or emulator.

### Model Setup
Upon first launch, PhotoLens will guide you to the **Model Configuration** screen.
1. Tap **Download Model** to fetch the `Gemma-2B` LiteRT model (approx. 1.5GB - 2GB).
2. Once downloaded, choose your preferred **Backend** (GPU is recommended for performance, CPU for compatibility).
3. The app is now ready to analyze your photos!

---

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details (Note: You may need to add a LICENSE file if it doesn't exist).

---

## 🤝 Contributing

Contributions are welcome! Whether it's fixing bugs, improving descriptions, or enhancing accessibility, please feel free to open a Pull Request.

---

## 💖 Acknowledgments

- Special thanks to the **Google AI Edge** team for the LiteRT-LM framework.
- Built with love for the accessibility community.
