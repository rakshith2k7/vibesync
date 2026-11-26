# VibeSync — Real-Time Mood-to-Playlist Project

## Folder Structure
- `netlify-deploy/index.html` — Complete standalone website (50+ regional songs across Kannada, Hindi, Tamil, Telugu, Malayalam, English & Mix, Spotify Embeds, Public Zero-Login Mode, Spotify PKCE Connect, Extension Simulator & Java Code Viewer).
- `chrome-extension/` — Ready-to-load Chrome/Edge Extension (Manifest V3).
- `java-backend/` — Spring Boot Java REST API (`MoodController`, `MoodAnalyzerService`, `SpotifyService`) for code demo & viva.

## 1. Put the Website Online for Everyone (30 Seconds)
1. Unzip `vibesync-project.zip`.
2. Go to https://app.netlify.com/drop and sign in with Google/GitHub.
3. Drag and drop the **`netlify-deploy`** folder onto the page.
4. Share the live `https://...netlify.app` link — works for everyone with zero login!

## 2. Load the Chrome Browser Extension
1. Open Chrome and go to `chrome://extensions`.
2. Turn on **Developer mode** (top right).
3. Click **Load unpacked** and select the **`chrome-extension`** folder.
4. (Optional) Edit `WEB_APP_URL` inside `chrome-extension/popup.js` to your live Netlify link.

## 3. Run the Java Backend (Optional for Viva)
```bash
cd java-backend
mvn spring-boot:run
```
API runs at `http://localhost:8080/api/playlist?mood=happy&language=Kannada&limit=50`.
