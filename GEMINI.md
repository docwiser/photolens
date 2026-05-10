# PhotoLens Workspace Guidance

## Architecture
- **Local-First Privacy**: All image analysis, OCR, and reasoning are performed entirely on-device using the `LiteRtLmManager`. We do not send photos to any cloud service.
- **Data Persistence**: `PhotoRepository` is the single source of truth, marrying MediaStore content with Room DB annotations (`PhotoLensDatabase`).
- **AI Integration**: The `LiteRtLmManager` uses a `ModelAdapter` pattern (e.g., `GemmaAdapter`) to translate standard app intents into model-specific prompts.

## UI Conventions
- **Jetpack Compose**: All new UI should be built in Compose, following Material 3 guidelines.
- **Accessibility**: Because this is an accessibility-first app, all `semantics` blocks must be meticulously maintained. Provide `contentDescription` for all meaningful images/icons, and use `heading()` for section titles.

## Adding Features
- When adding a new model, update `models.json` and ensure a corresponding `ModelAdapter` is registered if it requires custom prompt parsing.
- When modifying photo entities, update `PhotoDescriptionEntity` and increment the Room database version in `PhotoLensDatabase`.