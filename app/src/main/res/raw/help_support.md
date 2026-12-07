Welcome to PhotoLens Support. Whether you have a question, found a bug, or want to share feedback — you are in the right place. This page covers everything you need to get the most out of PhotoLens, and every way to reach me directly.

---

## Contact Support

PhotoLens is built and maintained by one person, and that person reads every single message. Do not hesitate to reach out — your feedback directly shapes how the app improves.

| Channel | Details | Response Time |
|---|---|---|
| **Email** | [info@susantswain.com](mailto:info@susantswain.com) | Within 2 business days |
| **WhatsApp** | [+91 98615 74469](https://wa.me/919861574469) | Faster — recommended for urgent issues |
| **Telegram** | [@susantswain](https://telegram.me/susantswain) | Faster — recommended for urgent issues |

> **Note:** Email volume is currently high, so replies may take up to 2 business days. For quicker support, WhatsApp or Telegram is strongly recommended.

---

## Frequently Asked Questions

### Getting Started

{(What is PhotoLens?)(PhotoLens is a photo gallery with on-device AI. It shows your photos and videos, organises them into albums and smart collections, and can describe photos, read text in them and answer questions about them — all without an internet connection once a model is downloaded.)}

{(Do I need to create an account to use PhotoLens?)(No. PhotoLens requires no account, no registration, and no sign-in of any kind. You install the app, open it, and it works. No email address, no password, no personal information is needed to access any feature.)}

{(Does PhotoLens work without an internet connection?)(Yes — and this is one of the most important things about PhotoLens.

All AI processing happens entirely on your device. The Gemma 4 model runs locally on your phone's hardware, which means PhotoLens works fully offline. No WiFi, no mobile data, no signal of any kind is required to generate photo descriptions.

This was a deliberate design decision, built from personal experience. PhotoLens should work wherever you are — including remote areas with no connectivity.)}

{(Is PhotoLens free?)(Yes, PhotoLens is completely free. There are no in-app purchases, no subscription tiers, no premium features locked behind a paywall. Every capability of the app is available to every user at no cost.)}

---

### Photo Descriptions

{(How do photo descriptions work?)(When you open a photo and tap the Generate Description button, PhotoLens passes the image to the Gemma 4 AI model running directly on your device. The model analyzes the photo — its subjects, composition, atmosphere, mood, and context — and produces a natural language description that appears under the photo.

Everything happens on your device. The photo never leaves your phone. No network request is made. The description is generated entirely from local computation on your device's GPU or NPU.)}

{(How do I generate a description for a photo?)(There are two ways:

Manual generation: Open any photo in your gallery and activate the Generate Description button. The description appears as it is written, usually within a few seconds.

Auto-generation: If you enable auto-generation in the app settings, PhotoLens will automatically attempt to describe photos as you browse through your gallery, without needing to press a button each time.

You can switch between these modes at any time in Settings.)}

{(What if the description is wrong or incomplete?)(AI models are not perfect, and descriptions can sometimes miss details, misidentify elements, or describe an image in a way that does not match what you know is in the photo.

If a description does not seem right, tap the Regenerate button to request a new description of the same photo. The model may produce a different and more accurate result on a second pass.

If a particular type of photo consistently produces poor descriptions, please contact me at info@susantswain.com or via WhatsApp. Specific examples help me understand where the model needs improvement.)}

{(Can PhotoLens describe photos of text, documents, or handwriting?)(Yes. The Gemma 4 model is multimodal and capable of reading and describing text visible within images, including printed documents, signs, labels, and in many cases handwritten text.

Results will vary depending on image quality, font clarity, angle, and lighting. For best results with document-style photos, try to capture the image straight-on with even lighting and minimal glare.)}

{(How long does it take to generate a description?)(Generation time depends on your device's hardware — specifically the GPU or NPU available for inference. On modern mid-range to flagship Android devices, descriptions typically generate within a few seconds. On older or lower-spec devices, it may take longer.)}

{(Why is description quality different for different photos?)(Several factors affect description quality:

Image clarity — blurry, dark, or low-resolution photos produce less accurate descriptions than sharp, well-lit images.

Subject complexity — a photo with one clear subject is easier to describe accurately than a crowded, complex scene.

Unusual angles or framing — extreme close-ups or unusual perspectives can reduce accuracy.

Image content — the Gemma 4 model has been trained on a wide variety of images but may be less confident with highly specialized, niche, or abstract visual content.

If you encounter consistently poor results for a certain type of photo, the Regenerate function is a good first step. Contacting support with examples also helps improve future versions.)}

---

### Privacy and Data

{(Are my photos private? Does anything leave my device?)(Yes, your photos are completely private. Nothing leaves your device — ever.

PhotoLens is architecturally designed so that all AI processing happens locally on your phone. There are no servers, no cloud uploads, no API calls to external services during photo description. The Developer has no access to your photos, your descriptions, or any information about how you use the app.

This is not just a policy promise. It is a technical reality. PhotoLens contains no code capable of transmitting your photos externally.)}

{(Does PhotoLens collect any usage data or analytics?)(No. PhotoLens does not include any analytics frameworks, behavioral tracking tools, crash reporters, or advertising SDKs. The Developer receives no information about how you use the app — not which features you use, how often you use them, or any other usage data.

What happens on your device stays on your device.)}

{(What permissions does PhotoLens request and why?)(Photos and videos — to show your gallery. On Android 14 and later you can allow all photos or only the ones you choose.

Microphone — only if you use voice typing in the chat. It is requested the first time you tap the microphone.

Notifications — to show model download progress.

Internet — only to download AI models. Your photos are never uploaded.

When you delete, move or rename photos that belong to another app, Android asks you to confirm each change.)}

{(Can I use PhotoLens to describe photos of sensitive documents?)(Yes, and this is one of the reasons on-device processing matters so much.

Many people photograph their mail, prescriptions, medical results, financial documents, and other sensitive materials because it is a practical way to access printed information. With PhotoLens, you can describe those images without sending them to any external server. Everything stays on your device.

Please ensure your device itself is secured with a strong lock screen and encryption, as the security of your photos ultimately depends on the security of your device.)}

---

### Technical and Device

{(Which Android devices and versions does PhotoLens support?)(PhotoLens is designed for modern Android devices running Android 9 (Pie) or later. The on-device AI features work best on devices with a capable GPU or NPU — most mid-range and flagship devices released in the last three to four years will perform well.

On older or lower-spec devices, AI description generation may be slower, and in some cases the Gemma 4 model may not run at full capability. Core gallery functionality will still work on less capable hardware.)}

{(How much storage space does PhotoLens require?)(The app itself is lightweight. However, the Gemma 4 model weights — required for on-device AI inference — add significant storage. Please ensure you have sufficient free storage on your device before installation.

The exact model size may vary depending on which variant is loaded. Check the app listing for current storage requirements.)}

{(The app is slow when generating descriptions. How can I improve performance?)(A few things that can help:

Close other resource-intensive apps running in the background before using PhotoLens, to free up RAM and GPU resources.

Ensure your device is not in a low-power or battery saver mode, as these can throttle the GPU and significantly slow inference.

Allow the device to cool down if it has been running hot — thermal throttling can reduce GPU performance.

If performance is consistently poor on your device, please contact support with your device model and Android version so it can be investigated.)}

{(The app crashed or is not opening. What should I do?)(First, try force-stopping the app from your device's app settings and reopening it.

If the problem continues, try clearing the app cache (Settings → Apps → PhotoLens → Storage → Clear Cache), then relaunch.

If neither of these works, please contact me with:

- Your device model
- Your Android version
- A description of what happened before the crash
- Approximately when the issue started

WhatsApp or Telegram is the fastest way to get a response for technical issues.)}

{(Will PhotoLens work in airplane mode?)(Yes, completely. Because all AI processing is on-device, PhotoLens works in airplane mode with no limitations. The photo description features are fully functional without any network connection of any kind.)}

---

### Feedback and Updates

{(How do I report a bug?)(Contact me directly through any of the support channels listed at the top of this page. When reporting a bug, the more detail you can provide, the faster it can be investigated:

- What were you trying to do?
- What happened instead?
- Does it happen consistently, or only sometimes?
- Your device model and Android version.

Screenshots or screen recordings shared via WhatsApp or Telegram are especially helpful for visual or layout issues.)}

{(How do I suggest a new feature?)(I welcome feature suggestions. You can send them through email, WhatsApp, or Telegram. There is no formal process. Just describe what you would find useful and why.

Every suggestion is read. Many of the improvements in PhotoLens have come directly from user feedback.)}

{(How will I know when there is an update?)(Updates are distributed through the Google Play Store. Enabling automatic updates for PhotoLens in your Play Store settings is the easiest way to ensure you always have the latest version.

Significant updates may also be announced through support channels.)}

---

*PhotoLens is developed independently by Susant Swain, Bhubaneswar, Odisha, India.*
