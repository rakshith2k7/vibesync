package com.vibesync.controller;

import com.vibesync.model.Song;
import com.vibesync.service.MoodAnalyzerService;
import com.vibesync.service.MoodAnalyzerService.MoodResult;
import com.vibesync.service.SpotifyService;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api")
@CrossOrigin(
        origins = "*",
        allowedHeaders = "*",
        methods = {RequestMethod.GET, RequestMethod.POST, RequestMethod.OPTIONS}
)
public class MoodController {

    private final MoodAnalyzerService moodAnalyzer;
    private final SpotifyService spotifyService;

    public MoodController(MoodAnalyzerService moodAnalyzer, SpotifyService spotifyService) {
        this.moodAnalyzer = moodAnalyzer;
        this.spotifyService = spotifyService;
    }

    @GetMapping("/playlist")
    public Map<String, Object> getPlaylist(
            @RequestParam(defaultValue = "happy") String mood,
            @RequestParam(defaultValue = "Kannada") String language,
            @RequestParam(defaultValue = "50") int limit) {

        String normalizedMood = spotifyService.normalizeMood(mood);
        String normalizedLang = spotifyService.normalizeLanguage(language);
        int targetCount = Math.max(limit, 50);

        List<Song> songs = spotifyService.fetchRegionalTracks(normalizedMood, normalizedLang, targetCount);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("mood", normalizedMood);
        response.put("language", normalizedLang);
        response.put("count", songs.size());
        response.put("tracks", songs);
        return response;
    }

    @PostMapping("/detect-mood")
    public Map<String, String> detectMood(@RequestBody(required = false) Map<String, String> body) {
        String text = body == null ? "" : body.getOrDefault("situation", "");
        MoodResult result = moodAnalyzer.analyzeWithReason(text);
        Map<String, String> response = new LinkedHashMap<>();
        response.put("situation", text);
        response.put("detectedMood", result.mood());
        response.put("reason", result.reason());
        return response;
    }
}
