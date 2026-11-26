package com.vibesync.service;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Deterministic keyword- and phrase-weighted analyzer that maps free-text user
 * situations to one of the 8 supported VibeSync moods and provides a concise reason.
 */
@Service
public class MoodAnalyzerService {

    public record MoodResult(String mood, String reason) {}

    private record MoodRule(String mood, String label, String description, List<String> phrases, List<String> keywords) {}

    private static final List<MoodRule> MOOD_RULES = List.of(
            new MoodRule(
                    "happy",
                    "Happy",
                    "celebratory, upbeat energy",
                    List.of("exam over", "exams over", "exams finished", "got the job", "good news", "road trip with friends", "party tonight", "feeling great"),
                    List.of("happy", "party", "trip", "celebrate", "celebrating", "celebration", "win", "won", "friends", "birthday", "excited", "joy", "weekend", "vacation", "passed", "placed", "fun")
            ),
            new MoodRule(
                    "stressed",
                    "Stressed / Calm",
                    "calm, soothing relief from pressure",
                    List.of("before exam", "exam tomorrow", "viva tomorrow", "running out of time", "too much pressure", "can't sleep", "feeling overwhelmed"),
                    List.of("stress", "stressed", "exam", "exams", "tension", "anxious", "anxiety", "tired", "exhausted", "deadline", "overwhelmed", "panic", "nervous", "pressure", "burnout", "headache")
            ),
            new MoodRule(
                    "focus",
                    "Focus / Study",
                    "deep concentration and study/coding flow",
                    List.of("deep work", "late night coding", "coding late", "exam preparation", "studying for", "working on project", "hackathon"),
                    List.of("code", "coding", "programming", "debug", "debugging", "study", "studying", "project", "viva", "assignment", "github", "leetcode", "focus", "reading", "notes", "research", "lab", "homework")
            ),
            new MoodRule(
                    "sad",
                    "Sad / Heartbreak",
                    "emotional, reflective comfort",
                    List.of("broke up", "feeling low", "feeling down", "miss someone", "missing you"),
                    List.of("sad", "heartbreak", "breakup", "alone", "lonely", "miss", "missing", "cry", "crying", "hurt", "depressed", "down", "low", "tears", "failed", "rejected", "grief")
            ),
            new MoodRule(
                    "energetic",
                    "Energetic / Workout",
                    "high-tempo adrenaline and movement",
                    List.of("at the gym", "gym session", "morning run", "working out", "pump up", "mass beats"),
                    List.of("gym", "workout", "run", "running", "jog", "cardio", "mass", "dance", "dancing", "hype", "pump", "pumped", "energy", "energetic", "sports", "cricket", "football", "dj", "club")
            ),
            new MoodRule(
                    "drive",
                    "Late-Night Drive",
                    "cruising highway and midnight vibes",
                    List.of("late night drive", "night drive", "long drive", "road trip", "highway ride", "midnight ride"),
                    List.of("drive", "driving", "highway", "bike", "car", "midnight", "ride", "riding", "cruising", "traffic", "night")
            ),
            new MoodRule(
                    "romantic",
                    "Romantic",
                    "warm love melodies and affection",
                    List.of("date night", "in love", "falling for", "thinking of her", "thinking of him"),
                    List.of("love", "crush", "date", "dating", "romantic", "romance", "couple", "girlfriend", "boyfriend", "partner", "anniversary", "valentine", "wedding", "melody")
            ),
            new MoodRule(
                    "chill",
                    "Chill / Lo-Fi",
                    "laid-back, cozy, and mellow vibes",
                    List.of("raining outside", "cup of coffee", "hanging out", "just chilling", "sunday morning"),
                    List.of("chill", "chilling", "lofi", "lo-fi", "rain", "rainy", "coffee", "tea", "chai", "relax", "relaxing", "evening", "sunset", "breeze", "lazy", "cozy", "calm", "peace", "peaceful")
            )
    );

    public String analyzeSituation(String situation) {
        return analyzeWithReason(situation).mood();
    }

    public MoodResult analyzeWithReason(String situation) {
        String raw = situation == null ? "" : situation.trim();
        if (raw.isEmpty()) {
            return new MoodResult("chill", "No situation text provided — defaulting to Chill / Lo-Fi.");
        }

        String lower = raw.toLowerCase(Locale.ROOT);
        MoodRule bestRule = null;
        int bestScore = 0;
        List<String> bestMatches = List.of();

        for (MoodRule rule : MOOD_RULES) {
            int score = 0;
            List<String> matched = new ArrayList<>();

            for (String phrase : rule.phrases()) {
                if (lower.contains(phrase)) {
                    score += 5;
                    matched.add(phrase);
                }
            }

            for (String kw : rule.keywords()) {
                if (containsWord(lower, kw)) {
                    score += 2;
                    if (!matched.contains(kw)) {
                        matched.add(kw);
                    }
                }
            }

            // "exam over" / "exams finished" should boost happy and avoid stressed overriding it
            if ("stressed".equals(rule.mood()) && (lower.contains("exam over") || lower.contains("exams over") || lower.contains("exams finished"))) {
                score = Math.max(0, score - 6);
            }

            if (score > bestScore) {
                bestScore = score;
                bestRule = rule;
                bestMatches = matched;
            }
        }

        if (bestRule == null || bestScore == 0) {
            return new MoodResult("chill", "No strong mood keywords detected in your situation — defaulting to Chill / Lo-Fi.");
        }

        String cues = String.join(", ", bestMatches.stream().limit(3).map(m -> "\"" + m + "\"").toList());
        String reason = "Matched " + bestRule.label() + " cues (" + cues + ") for " + bestRule.description() + ".";
        return new MoodResult(bestRule.mood(), reason);
    }

    private boolean containsWord(String text, String keyword) {
        if (keyword.contains(" ") || keyword.contains("-")) {
            return text.contains(keyword);
        }
        Pattern pattern = Pattern.compile("(?<![a-z0-9])" + Pattern.quote(keyword) + "(?![a-z0-9])");
        return pattern.matcher(text).find();
    }
}
