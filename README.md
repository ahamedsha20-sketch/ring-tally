# Ring Tally

Android app for the BSTWSH tasbeeh ring. Keeps a running total that only a PIN can reset, counts in the background, and has a home-screen widget.

- Ring service 0xAE30, notify characteristic 0xAE02, count packet `AA 03 hi lo`.
- Pushing to `main` builds the app on GitHub and publishes `RingTally.apk` under Releases ("latest").
