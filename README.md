# SignMada (Android)

**SignMada** is an offline-first Malagasy Sign Language (*Tenin'ny Tanana Malagasy*) dictionary and interactive signing avatar application built with **Kotlin** and **Jetpack Compose (Material 3)**.

## Features
- **871 Malagasy Signs Corpus**: All 871 MediaPipe Holistic keypoint sequences compressed into compact `.sgn` binary streams (`app/src/main/assets/signs/`).
- **60fps Interactive Signing Avatar**: Real-time Compose `Canvas` avatar rendering upper-body skeletal kinematics, expressive facial contours (eyes, eyebrows, lips, oval), articulated 21-point hands, frame interpolation, scrubbing, speed controls (`0.5x`, `1.0x`, `1.5x`), looping, and hand-tracking quality indicators.
- **119 Annotated Signing Videos**: Native offline MP4 playback (`app/src/main/assets/videos/`) with seamless mode switching between Avatar and Annotated Video.
- **Dictionary Search & Categories**: Filter across 871 signs by keyword, topic category, or video availability.
- **Saved Bookmarks & Phrase Sequence**: Persistent favorites via Jetpack DataStore and a continuous multi-word Malagasy phrase sequence player.
