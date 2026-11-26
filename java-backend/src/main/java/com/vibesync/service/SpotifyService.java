package com.vibesync.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vibesync.model.Song;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Fetches 50+ real regional tracks via the public iTunes India Search API
 * and supplements with a built-in regional fallback catalog so every language
 * and mood always returns at least 50 playable/linkable tracks.
 */
@Service
public class SpotifyService {

    private static final Logger log = LoggerFactory.getLogger(SpotifyService.class);
    private static final List<String> SUPPORTED_LANGUAGES = List.of(
            "Kannada", "Hindi", "Tamil", "Telugu", "Malayalam", "English", "Mix"
    );
    private static final Set<String> SUPPORTED_MOODS = Set.of(
            "happy", "sad", "chill", "energetic", "focus", "stressed", "drive", "romantic"
    );

    private static final Map<String, Map<String, String>> SEARCH_TERMS = Map.of(
            "Kannada", Map.of(
                    "happy", "Kannada hit songs",
                    "sad", "Kannada sad melody songs",
                    "chill", "Kannada melody songs",
                    "energetic", "Kannada mass dance songs",
                    "focus", "Kannada acoustic instrumental",
                    "stressed", "Kannada peaceful melody",
                    "drive", "Kannada road trip melody",
                    "romantic", "Kannada romantic love songs"
            ),
            "Hindi", Map.of(
                    "happy", "Bollywood party happy songs",
                    "sad", "Arijit Singh sad songs",
                    "chill", "Hindi lofi chill songs",
                    "energetic", "Bollywood workout dance songs",
                    "focus", "Hindi acoustic study instrumental",
                    "stressed", "Hindi peaceful soothing songs",
                    "drive", "Hindi long drive songs",
                    "romantic", "Bollywood romantic love songs"
            ),
            "Tamil", Map.of(
                    "happy", "Anirudh Tamil hit songs",
                    "sad", "Tamil sad melody songs",
                    "chill", "AR Rahman Tamil chill songs",
                    "energetic", "Tamil kuthu mass songs",
                    "focus", "Tamil instrumental melody",
                    "stressed", "Ilaiyaraaja calm Tamil songs",
                    "drive", "Tamil night drive melody",
                    "romantic", "Tamil romantic love songs"
            ),
            "Telugu", Map.of(
                    "happy", "Telugu hit party songs",
                    "sad", "Telugu sad heartbreak songs",
                    "chill", "Telugu melody chill songs",
                    "energetic", "Telugu mass dance songs",
                    "focus", "Telugu acoustic melody",
                    "stressed", "Telugu soothing melody",
                    "drive", "Telugu highway melody",
                    "romantic", "Telugu romantic love songs"
            ),
            "Malayalam", Map.of(
                    "happy", "Malayalam hit feel good songs",
                    "sad", "Malayalam sad melody songs",
                    "chill", "Malayalam chill melody",
                    "energetic", "Malayalam energetic dance songs",
                    "focus", "Malayalam acoustic calm",
                    "stressed", "Malayalam peaceful songs",
                    "drive", "Malayalam rain drive songs",
                    "romantic", "Malayalam romantic love songs"
            ),
            "English", Map.of(
                    "happy", "Pop feel good hits",
                    "sad", "English sad pop ballads",
                    "chill", "Lofi chill beats",
                    "energetic", "Workout hip hop pop hits",
                    "focus", "Deep focus study instrumental",
                    "stressed", "Calm acoustic ambient",
                    "drive", "Synthwave midnight drive",
                    "romantic", "English romantic love songs"
            ),
            "Mix", Map.of(
                    "happy", "Indian pop Kannada Hindi hits",
                    "sad", "Indian sad melody songs",
                    "chill", "Indian lofi chill mix",
                    "energetic", "Indian party workout hits",
                    "focus", "Study lofi instrumental",
                    "stressed", "Calm soothing Indian melody",
                    "drive", "Indian road trip hits",
                    "romantic", "Indian romantic melody hits"
            )
    );

    private static final Map<String, List<String[]>> REGIONAL_CATALOG = buildCatalog();

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SpotifyService() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4500);
        factory.setReadTimeout(6000);
        this.restTemplate = new RestTemplate(factory);
    }

    public String normalizeMood(String mood) {
        if (mood == null) return "happy";
        String lower = mood.trim().toLowerCase(Locale.ROOT);
        return SUPPORTED_MOODS.contains(lower) ? lower : "happy";
    }

    public String normalizeLanguage(String language) {
        if (language == null) return "Kannada";
        String trimmed = language.trim();
        for (String lang : SUPPORTED_LANGUAGES) {
            if (lang.equalsIgnoreCase(trimmed)) {
                return lang;
            }
        }
        return "Kannada";
    }

    public List<Song> fetchRegionalTracks(String mood, String language, int minCount) {
        String safeMood = normalizeMood(mood);
        String safeLang = normalizeLanguage(language);
        int required = Math.max(minCount, 50);

        String query = SEARCH_TERMS
                .getOrDefault(safeLang, Map.of())
                .getOrDefault(safeMood, safeLang + " " + safeMood + " songs");

        List<Song> combined = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();

        // 1. Live fetch from public iTunes India Search API (returns real artwork & 30s previewUrl)
        for (Song liveSong : fetchFromItunesIndia(query)) {
            addUnique(combined, seenKeys, liveSong);
        }

        // If a query returned fewer than required tracks (e.g. niche instrumental query), broaden once with language hits
        if (combined.size() < required) {
            String fallbackQuery = "Mix".equals(safeLang) ? "Indian hit songs" : safeLang + " hit songs";
            if (!fallbackQuery.equalsIgnoreCase(query)) {
                for (Song extraSong : fetchFromItunesIndia(fallbackQuery)) {
                    addUnique(combined, seenKeys, extraSong);
                }
            }
        }

        // 2. Supplement with built-in curated regional catalog so 50+ real songs are always guaranteed
        for (Song catalogSong : getCatalogTracks(safeLang)) {
            addUnique(combined, seenKeys, catalogSong);
        }

        // 3. If caller requested > 50 and still short (e.g. limit=100), pull additional tracks across Mix catalog
        if (combined.size() < required) {
            for (Song mixSong : getCatalogTracks("Mix")) {
                addUnique(combined, seenKeys, mixSong);
                if (combined.size() >= required) break;
            }
        }

        return combined;
    }

    private List<Song> fetchFromItunesIndia(String query) {
        List<Song> tracks = new ArrayList<>();
        try {
            String encoded = encodeUrlComponent(query);
            String url = "https://itunes.apple.com/search?country=IN&media=music&limit=50&term=" + encoded;
            String rawJson = restTemplate.getForObject(url, String.class);
            if (rawJson == null || rawJson.isBlank()) {
                return tracks;
            }
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode results = root.path("results");
            if (results.isArray()) {
                for (JsonNode item : results) {
                    String title = item.path("trackName").asText("").trim();
                    String artist = item.path("artistName").asText("").trim();
                    if (title.isEmpty() || artist.isEmpty()) continue;

                    String artwork = item.path("artworkUrl100").asText("");
                    String previewUrl = item.path("previewUrl").asText("");
                    String spotifyUrl = buildSpotifySearchUrl(title + " " + artist);
                    tracks.add(new Song(title, artist, artwork, previewUrl, spotifyUrl));
                }
            }
        } catch (Exception ex) {
            log.warn("iTunes India API fetch failed for query '{}', using regional fallback catalog: {}", query, ex.getMessage());
        }
        return tracks;
    }

    private List<Song> getCatalogTracks(String language) {
        List<String[]> rows = new ArrayList<>();
        if ("Mix".equalsIgnoreCase(language)) {
            for (String lang : List.of("Kannada", "Hindi", "Tamil", "Telugu", "Malayalam", "English")) {
                List<String[]> langRows = REGIONAL_CATALOG.getOrDefault(lang, List.of());
                rows.addAll(langRows.subList(0, Math.min(10, langRows.size())));
            }
        } else {
            rows.addAll(REGIONAL_CATALOG.getOrDefault(language, REGIONAL_CATALOG.get("Kannada")));
        }

        List<Song> songs = new ArrayList<>(rows.size());
        for (String[] pair : rows) {
            String title = pair[0];
            String artist = pair[1];
            String primaryArtist = artist.split("•")[0].trim();
            songs.add(new Song(title, artist, "", "", buildSpotifySearchUrl(title + " " + primaryArtist)));
        }
        return songs;
    }

    private void addUnique(List<Song> target, Set<String> seenKeys, Song song) {
        String key = (song.title() + "|" + song.artist()).toLowerCase(Locale.ROOT);
        if (seenKeys.add(key)) {
            target.add(song);
        }
    }

    private String buildSpotifySearchUrl(String searchTerm) {
        return "https://open.spotify.com/search/" + encodeUrlComponent(searchTerm);
    }

    private String encodeUrlComponent(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static Map<String, List<String[]>> buildCatalog() {
        Map<String, List<String[]>> catalog = new LinkedHashMap<>();

        catalog.put("Kannada", List.of(
                new String[]{"Belageddu", "Vijay Prakash • Kirik Party"},
                new String[]{"Singara Siriye", "Vijay Prakash • Kantara"},
                new String[]{"Dwapara", "Jaskaran Singh • Krishnam Pranaya Sakhi"},
                new String[]{"Sapta Sagaradaache Ello", "Kapil Kapilan • Charan Raj"},
                new String[]{"Ninna Gungalli", "Sanjith Hegde • Sarkari Hi. Pra. Shaale"},
                new String[]{"Mayavi", "Sonu Nigam • Sanjith Hegde"},
                new String[]{"Kanasina Loka", "Armaan Malik • Mungaru Male"},
                new String[]{"Anisuthide", "Sonu Nigam • Mungaru Male"},
                new String[]{"Mungaru Maleye", "Sonu Nigam • Mano Murthy"},
                new String[]{"Paravashanadenu", "Sonu Nigam • Paramathma"},
                new String[]{"Ninnindale", "Sonu Nigam • Milana"},
                new String[]{"Salaam Rocky Bhai", "Vijay Prakash • KGF"},
                new String[]{"Dheera Dheera", "Ananya Bhat • KGF"},
                new String[]{"Toofan", "Sandesh Datta Naik • KGF 2"},
                new String[]{"Mehabooba", "Ananya Bhat • KGF 2"},
                new String[]{"Chuttu Chuttu", "Ravindra Soragavi • Raambo 2"},
                new String[]{"Ra Ra Rakkamma", "Nakash Aziz • Vikrant Rona"},
                new String[]{"Tagaru Banthu Tagaru", "Anthony Daasan • Tagaru"},
                new String[]{"Kariya I Love You", "Chandan Shetty • Duniya"},
                new String[]{"Kavithe Kavithe", "Vijay Prakash • Gaalipata"},
                new String[]{"Minchagi Neenu", "Sonu Nigam • Gaalipata"},
                new String[]{"Ninna Danigaagi", "Shreya Ghoshal • Savaari 2"},
                new String[]{"Usire Usire", "Rajesh Krishnan • Huchcha"},
                new String[]{"Jotheyali", "S. P. Balasubrahmanyam • Geetha"},
                new String[]{"Santhoshakke", "S. P. Balasubrahmanyam • Geetha"},
                new String[]{"Aakashadaage", "Sonu Nigam • Gaalipata"},
                new String[]{"Neene Modalu Neene Kone", "Shreya Ghoshal • Kiss"},
                new String[]{"Kagadada Doniyalli", "Vasuki Vaibhav • Kirik Party"},
                new String[]{"Thirboki Jeevana", "B. Ajaneesh Loknath • Kirik Party"},
                new String[]{"Hey Who Are You", "Bharath BJ • Kirik Party"},
                new String[]{"Katheyonda Helide", "Varun Ramachandra • Kirik Party"},
                new String[]{"Onde Samane", "Sanjith Hegde • Dia"},
                new String[]{"Soul of Dia", "B. Ajaneesh Loknath • Dia"},
                new String[]{"Yeno Yeno Aagide", "Rajesh Krishnan • Googly"},
                new String[]{"Bisilu Kudureyondu", "Rajesh Krishnan • Googly"},
                new String[]{"Neenire Saniha", "Shreya Ghoshal • Kirik Party"},
                new String[]{"Bombe Helutaite", "Vijay Prakash • Raajakumara"},
                new String[]{"Appu Dance", "Santosh Venky • Raajakumara"},
                new String[]{"Yaakingagidhe", "Puneeth Rajkumar • Raajakumara"},
                new String[]{"Ee Sanje Yakagide", "Sonu Nigam • Geleya"},
                new String[]{"Maleyali Jotheyali", "Sonu Nigam • Maleyali Jotheyali"},
                new String[]{"Yenagali Munde Saagu Nee", "Sonu Nigam • Mussanje Maathu"},
                new String[]{"Mussanje Mathali", "Sridhar V Sambhram • Mussanje Maathu"},
                new String[]{"Kaanadante Maayavadanu", "Puneeth Rajkumar • Chalisuva Modagalu"},
                new String[]{"Huttidare Kannada Nadalli", "Dr. Rajkumar • Aakasmika"},
                new String[]{"Baare Baare", "P. B. Sreenivas • Naagarahaavu"},
                new String[]{"Naguva Nayana", "S. P. Balasubrahmanyam • Pallavi Anupallavi"},
                new String[]{"O Meghave", "Sanjith Hegde • Love Mocktail"},
                new String[]{"Kanna Haniyondhu", "Raghu Dixit • Love Mocktail"},
                new String[]{"Love You Chinna", "Shruthi VS • Love Mocktail"}
        ));

        catalog.put("Hindi", List.of(
                new String[]{"Kesariya", "Arijit Singh • Brahmastra"},
                new String[]{"Tum Hi Ho", "Arijit Singh • Aashiqui 2"},
                new String[]{"Apna Bana Le", "Arijit Singh • Bhediya"},
                new String[]{"Chaleya", "Arijit Singh • Jawan"},
                new String[]{"Satranga", "Arijit Singh • Animal"},
                new String[]{"Heeriye", "Jasleen Royal & Arijit Singh"},
                new String[]{"Raataan Lambiyan", "Jubin Nautiyal • Shershaah"},
                new String[]{"Channa Mereya", "Arijit Singh • Ae Dil Hai Mushkil"},
                new String[]{"Agar Tum Saath Ho", "Alka Yagnik & Arijit Singh"},
                new String[]{"Kun Faya Kun", "A.R. Rahman • Rockstar"},
                new String[]{"Ilahi", "Arijit Singh • Yeh Jawaani Hai Deewani"},
                new String[]{"Badtameez Dil", "Benny Dayal • YJHD"},
                new String[]{"Kabira", "Tochi Raina & Rekha Bhardwaj"},
                new String[]{"Subhanallah", "Sreeram & Shilpa Rao"},
                new String[]{"Kar Gayi Chull", "Badshah • Kapoor & Sons"},
                new String[]{"Kala Chashma", "Amar Arshi & Neha Kakkar"},
                new String[]{"Zinda", "Siddharth Mahadevan • Bhaag Milkha Bhaag"},
                new String[]{"Sultan Title Track", "Sukhwinder Singh • Sultan"},
                new String[]{"Apna Time Aayega", "Ranveer Singh • Gully Boy"},
                new String[]{"Tera Ban Jaunga", "Akhil Sachdeva • Kabir Singh"},
                new String[]{"Bekhayali", "Sachet Tandon • Kabir Singh"},
                new String[]{"Shayad", "Arijit Singh • Love Aaj Kal"},
                new String[]{"Ghungroo", "Arijit Singh & Shilpa Rao • War"},
                new String[]{"Makhna", "Tanishk Bagchi • Drive"},
                new String[]{"Dil Dhadakne Do", "Priyanka Chopra & Farhan Akhtar"},
                new String[]{"Senorita", "Farhan Akhtar • ZNMD"},
                new String[]{"Khwabon Ke Parindey", "Mohit Chauhan • ZNMD"},
                new String[]{"Sooraj Dooba Hain", "Arijit Singh • Roy"},
                new String[]{"Safarnama", "Lucky Ali • Tamasha"},
                new String[]{"O Saathi", "Atif Aslam • Baaghi 2"},
                new String[]{"Pehla Nasha", "Udit Narayan • Jo Jeeta Wohi Sikandar"},
                new String[]{"Tujh Mein Rab Dikhta Hai", "Roop Kumar Rathod"},
                new String[]{"Kal Ho Naa Ho", "Sonu Nigam"},
                new String[]{"Suraj Hua Maddham", "Sonu Nigam & Alka Yagnik"},
                new String[]{"Tere Bina", "A.R. Rahman • Guru"},
                new String[]{"Nadaan Parinde", "Mohit Chauhan • Rockstar"},
                new String[]{"Phir Se Ud Chala", "Mohit Chauhan • Rockstar"},
                new String[]{"Iktara", "Kavita Seth • Wake Up Sid"},
                new String[]{"Kaisi Hai Yeh Rut", "Srinivas • Dil Chahta Hai"},
                new String[]{"Dil Chahta Hai", "Shankar Mahadevan"},
                new String[]{"Mitwa", "Shafqat Amanat Ali • KANK"},
                new String[]{"Ranjha", "B Praak & Jasleen Royal"},
                new String[]{"Tera Yaar Hoon Main", "Arijit Singh"},
                new String[]{"Ve Maahi", "Arijit Singh • Kesari"},
                new String[]{"Khairiyat", "Arijit Singh • Chhichhore"},
                new String[]{"Hawayein", "Arijit Singh • JHMS"},
                new String[]{"Zaalima", "Arijit Singh • Raees"},
                new String[]{"Pee Loon", "Mohit Chauhan"},
                new String[]{"Tu Jaane Na", "Atif Aslam"},
                new String[]{"O Maahi", "Arijit Singh • Dunki"}
        ));

        catalog.put("Tamil", List.of(
                new String[]{"Why This Kolaveri Di", "Dhanush & Anirudh"},
                new String[]{"Arabic Kuthu", "Anirudh & Jonita Gandhi"},
                new String[]{"Naa Ready", "Vijay & Anirudh • Leo"},
                new String[]{"Vaathi Coming", "Anirudh • Master"},
                new String[]{"Kaavaalaa", "Shilpa Rao & Anirudh • Jailer"},
                new String[]{"Hukum", "Anirudh • Jailer"},
                new String[]{"Munbe Vaa", "Shreya Ghoshal • Sillunu Oru Kaadhal"},
                new String[]{"Vaseegara", "Bombay Jayashri • Minnale"},
                new String[]{"Nenjukkul Peidhidum", "Hariharan • Vaaranam Aayiram"},
                new String[]{"New York Nagaram", "A.R. Rahman • Sillunu Oru Kaadhal"},
                new String[]{"Uyire Uyire", "Hariharan • Bombay"},
                new String[]{"Pachai Nirame", "Hariharan • Alaipayuthey"},
                new String[]{"Snehithane", "Sadhana Sargam • Alaipayuthey"},
                new String[]{"Enna Solla Pogirai", "Shankar Mahadevan"},
                new String[]{"Kannathil Muthamittal", "Chinmayi • A.R. Rahman"},
                new String[]{"Rowdy Baby", "Dhanush & Dhee • Maari 2"},
                new String[]{"Enjoy Enjaami", "Dhee & Arivu"},
                new String[]{"Katchi Sera", "Sai Abhyankkar"},
                new String[]{"Aasa Kooda", "Sai Abhyankkar"},
                new String[]{"Kanmani Anbodu", "Kamal Haasan • Guna"},
                new String[]{"Thenpandi Cheemayile", "Ilaiyaraaja • Nayakan"},
                new String[]{"Sundari Kannal", "S. P. Balasubrahmanyam • Thalapathi"},
                new String[]{"Mandram Vandha", "S. P. Balasubrahmanyam • Mouna Ragam"},
                new String[]{"Poongatrile", "Unni Menon • Uyire"},
                new String[]{"Thalli Pogathey", "Sid Sriram • AYM"},
                new String[]{"Ennodu Nee Irundhaal", "Sid Sriram • I"},
                new String[]{"Maruvaarthai", "Sid Sriram • ENPT"},
                new String[]{"Kadhaippoma", "Sid Sriram • Oh My Kadavule"},
                new String[]{"Selfie Pulla", "Vijay & Anirudh • Kaththi"},
                new String[]{"Aaluma Doluma", "Anirudh • Vedalam"},
                new String[]{"Don'u Don'u Don'u", "Anirudh • Maari"},
                new String[]{"Vikram Title Track", "Anirudh • Vikram"},
                new String[]{"Pathala Pathala", "Kamal Haasan • Vikram"},
                new String[]{"Megham Karukatha", "Dhanush • Thiruchitrambalam"},
                new String[]{"Thenmozhi", "Santhosh Narayanan"},
                new String[]{"Thaai Kelavi", "Dhanush & Anirudh"},
                new String[]{"Oru Maalai", "Karthik • Ghajini"},
                new String[]{"Suttum Vizhi", "Sriram Parthasarathy • Ghajini"},
                new String[]{"Hosanna", "Vijay Prakash • VTV"},
                new String[]{"Mannipaaya", "A.R. Rahman & Shreya Ghoshal"},
                new String[]{"Aaromale", "Alphons Joseph • VTV"},
                new String[]{"Anbil Avan", "Devan Ekambaram • VTV"},
                new String[]{"Yaanji", "Anirudh & Shakthisree Gopalan"},
                new String[]{"Idhazhin Oram", "Ajesh & Anirudh • 3"},
                new String[]{"Po Nee Po", "Mohit Chauhan • 3"},
                new String[]{"Kannazhaga", "Dhanush & Shruti Haasan • 3"},
                new String[]{"Vennilave Vennilave", "Hariharan • Minsara Kanavu"},
                new String[]{"Malargale", "K. S. Chithra • Love Birds"},
                new String[]{"Narumugaye", "P. Unnikrishnan • Iruvar"},
                new String[]{"Pudhu Vellai Mazhai", "Sujatha • Roja"}
        ));

        catalog.put("Telugu", List.of(
                new String[]{"Naatu Naatu", "Rahul Sipligunj • RRR"},
                new String[]{"Butta Bomma", "Armaan Malik • Ala Vaikunthapurramuloo"},
                new String[]{"Samajavaragamana", "Sid Sriram • AVPL"},
                new String[]{"Srivalli", "Sid Sriram • Pushpa"},
                new String[]{"Oo Antava", "Indravathi Chauhan • Pushpa"},
                new String[]{"Inkem Inkem", "Sid Sriram • Geetha Govindam"},
                new String[]{"Kalaavathi", "Sid Sriram • Sarkaru Vaari Paata"},
                new String[]{"Natu Natu Mass Mix", "M.M. Keeravaani • RRR"},
                new String[]{"Ramuloo Ramulaa", "Anurag Kulkarni • AVPL"},
                new String[]{"Seeti Maar", "Jaspreet Jasz • DJ"},
                new String[]{"Mind Block", "Blaaze • Sarileru Neekevvaru"},
                new String[]{"Saami Saami", "Mounika Yadav • Pushpa"},
                new String[]{"Kurchi Madathapetti", "Sahithi Chaganti • Guntur Kaaram"},
                new String[]{"Chuttamalle", "Shilpa Rao • Devara"},
                new String[]{"Fear Song", "Anirudh • Devara"},
                new String[]{"Nuvvostanante", "Chitra • Varsham"},
                new String[]{"Mellaga", "S. P. B. Charan • Varsham"},
                new String[]{"Nammaka Tappani", "Sagar • Bommarillu"},
                new String[]{"Appudo Ippudo", "Siddharth • Bommarillu"},
                new String[]{"Aakasam Ammayaithe", "Shankar Mahadevan • Gabbar Singh"},
                new String[]{"Kevvu Keka", "Mamta Sharma • Gabbar Singh"},
                new String[]{"Maguva Maguva", "Sid Sriram • Vakeel Saab"},
                new String[]{"Undiporaadhey", "Sid Sriram • Hushaaru"},
                new String[]{"Priyathama Priyathama", "Chinmayi • Majili"},
                new String[]{"Yenti Yenti", "Chinmayi • Geetha Govindam"},
                new String[]{"Vachinde", "Madhu Priya • Fidaa"},
                new String[]{"Hey Pillagada", "Sinov Raj • Fidaa"},
                new String[]{"Nee Kannu Neeli Samudram", "Javed Ali • Uppena"},
                new String[]{"Rangamma Mangamma", "M.M. Manasi • Rangasthalam"},
                new String[]{"Jigelu Rani", "Rela Kumar • Rangasthalam"},
                new String[]{"Yentha Sakkagunnave", "Devi Sri Prasad • Rangasthalam"},
                new String[]{"Telusa Telusa", "Jubin Nautiyal • Sarrainodu"},
                new String[]{"Blockbuster", "Shreya Ghoshal • Sarrainodu"},
                new String[]{"Dosti", "Hemachandra • RRR"},
                new String[]{"Komuram Bheemudo", "Kaala Bhairava • RRR"},
                new String[]{"Oh Sita Hey Rama", "SPB Charan • Sita Ramam"},
                new String[]{"Inthandham", "SPB Charan • Sita Ramam"},
                new String[]{"Kaanunna Kalyanam", "Anurag Kulkarni • Sita Ramam"},
                new String[]{"Darshana (Telugu)", "Hesham Abdul Wahab"},
                new String[]{"Ninnu Kori", "Chitra • Gharshana"},
                new String[]{"Cheliya Cheliya", "Harini • Gharshana"},
                new String[]{"Aaradugula Bullettu", "Vijay Prakash • Attarintiki Daredi"},
                new String[]{"Bapu Gari Bommo", "Shankar Mahadevan"},
                new String[]{"Pilla Raa", "Anurag Kulkarni • RX 100"},
                new String[]{"Adiga Adiga", "Sid Sriram • Ninnu Kori"},
                new String[]{"Unnatundi Gundey", "Karthik • Ninnu Kori"},
                new String[]{"Chitti", "Ram Miriyala • Jathi Ratnalu"},
                new String[]{"Maate Vinadhuga", "Sid Sriram • Taxiwaala"},
                new String[]{"Ammaye Sannaga", "Udit Narayan • Kushi"},
                new String[]{"Ye Mera Jaha", "KK • Kushi"}
        ));

        catalog.put("Malayalam", List.of(
                new String[]{"Jimikki Kammal", "Vineeth Sreenivasan • Velipadinte Pusthakam"},
                new String[]{"Malare", "Vijay Yesudas • Premam"},
                new String[]{"Darshana", "Hesham Abdul Wahab • Hridayam"},
                new String[]{"Illuminati", "Dabzee • Aavesham"},
                new String[]{"Kudukku", "Vineeth Sreenivasan • Love Action Drama"},
                new String[]{"Jeevamshamayi", "K. S. Harisankar • Theevandi"},
                new String[]{"Aaradhike", "Sooraj Santhosh • Ambili"},
                new String[]{"Uyire", "Sid Sriram • Minnal Murali"},
                new String[]{"Kuthanthram", "Vedan • Manjummel Boys"},
                new String[]{"Nebulakal", "Pradeep Kumar • Manjummel Boys"},
                new String[]{"Telangana Bommalu", "Sushin Shyam • Aavesham"},
                new String[]{"Armadham", "Pranavam Sasi • Aavesham"},
                new String[]{"Entammede Jimikki", "Shaan Rahman"},
                new String[]{"Appangal Embadum", "Anna Katharina • Ustad Hotel"},
                new String[]{"Vaathilil Aa Vaathilil", "Haricharan • Ustad Hotel"},
                new String[]{"Thaniye Mizhikal", "Sooraj Santhosh • Guppy"},
                new String[]{"Mazha Paadum", "Haricharan • Sunday Holiday"},
                new String[]{"Pavizha Mazha", "K. S. Harisankar • Athiran"},
                new String[]{"Nokki Nokki", "Abhay Jodhpurkar • Jomonte Suvisheshangal"},
                new String[]{"Neelaakasham", "Rex Vijayan • NPCB"},
                new String[]{"Thaazhvaram", "Sushin Shyam • NPCB"},
                new String[]{"Aluva Puzha", "Vineeth Sreenivasan • Premam"},
                new String[]{"Rockaankuthu", "Anirudh • Premam"},
                new String[]{"Kalippu", "Murali Gopy • Premam"},
                new String[]{"Scene Contra", "Shabareesh Varma • Premam"},
                new String[]{"Manikya Malaraya Poovi", "Vineeth Sreenivasan"},
                new String[]{"Poomaram", "Faisal Razi • Poomaram"},
                new String[]{"Lailakame", "Haricharan • Ezra"},
                new String[]{"Thambiraan", "Sushin Shyam • Ezra"},
                new String[]{"Parayuvaan", "Sid Sriram • Ishq"},
                new String[]{"Aayiram Kannumaai", "K. J. Yesudas • Nokkethadhoorathu"},
                new String[]{"Harimuraleeravam", "K. J. Yesudas • Aaram Thampuran"},
                new String[]{"Devasangeetham", "K. J. Yesudas • Guru"},
                new String[]{"Pramadavanam", "K. J. Yesudas • His Highness Abdullah"},
                new String[]{"Oru Pushpam Mathramen", "K. J. Yesudas"},
                new String[]{"Kandu Randu Kannu", "Shaan Rahman"},
                new String[]{"Onakka Munthiri", "Divya Vineeth • Hridayam"},
                new String[]{"Pottu Thotta Pournami", "Sachin Balu • Hridayam"},
                new String[]{"Nagumo", "Arvind Venugopal • Hridayam"},
                new String[]{"Puthiyoru Lokam", "Vimal Roy • Hridayam"},
                new String[]{"Mini Maharani", "Kapil Kapilan • Premalu"},
                new String[]{"Jaada", "Sreenath Bhasi • Aavesham"},
                new String[]{"Odimaga", "Dabzee • Aavesham"},
                new String[]{"Kiliye Kiliye", "S. Janaki • Aa Raathri"},
                new String[]{"Karale Nin Kai Pidichal", "P. Jayachandran • Devadoothan"},
                new String[]{"Poove Sempoove", "K. J. Yesudas"},
                new String[]{"Vennila Chandanakinnam", "M. G. Sreekumar"},
                new String[]{"Chingamasam", "Shankar Mahadevan • Meesa Madhavan"},
                new String[]{"Ente Ellam Ellam Alle", "K. J. Yesudas • Meesa Madhavan"},
                new String[]{"Kanneer Poovinte", "M. G. Sreekumar • Kireedam"}
        ));

        catalog.put("English", List.of(
                new String[]{"Blinding Lights", "The Weeknd"},
                new String[]{"Levitating", "Dua Lipa"},
                new String[]{"Shape of You", "Ed Sheeran"},
                new String[]{"Starboy", "The Weeknd & Daft Punk"},
                new String[]{"As It Was", "Harry Styles"},
                new String[]{"Heat Waves", "Glass Animals"},
                new String[]{"Someone You Loved", "Lewis Capaldi"},
                new String[]{"Sunflower", "Post Malone & Swae Lee"},
                new String[]{"Believer", "Imagine Dragons"},
                new String[]{"Thunder", "Imagine Dragons"},
                new String[]{"Counting Stars", "OneRepublic"},
                new String[]{"Night Changes", "One Direction"},
                new String[]{"Perfect", "Ed Sheeran"},
                new String[]{"Photograph", "Ed Sheeran"},
                new String[]{"Lovely", "Billie Eilish & Khalid"},
                new String[]{"Birds of a Feather", "Billie Eilish"},
                new String[]{"Espresso", "Sabrina Carpenter"},
                new String[]{"Cruel Summer", "Taylor Swift"},
                new String[]{"Anti-Hero", "Taylor Swift"},
                new String[]{"Blank Space", "Taylor Swift"},
                new String[]{"Flowers", "Miley Cyrus"},
                new String[]{"Stay", "The Kid LAROI & Justin Bieber"},
                new String[]{"Peaches", "Justin Bieber"},
                new String[]{"Uptown Funk", "Mark Ronson & Bruno Mars"},
                new String[]{"Locked Out of Heaven", "Bruno Mars"},
                new String[]{"Die With A Smile", "Lady Gaga & Bruno Mars"},
                new String[]{"Viva La Vida", "Coldplay"},
                new String[]{"Yellow", "Coldplay"},
                new String[]{"Fix You", "Coldplay"},
                new String[]{"A Sky Full of Stars", "Coldplay"},
                new String[]{"Hymn for the Weekend", "Coldplay"},
                new String[]{"Closer", "The Chainsmokers & Halsey"},
                new String[]{"Something Just Like This", "Coldplay & Chainsmokers"},
                new String[]{"Wake Me Up", "Avicii"},
                new String[]{"The Nights", "Avicii"},
                new String[]{"Levels", "Avicii"},
                new String[]{"Faded", "Alan Walker"},
                new String[]{"Alone", "Alan Walker"},
                new String[]{"Lose Yourself", "Eminem"},
                new String[]{"Till I Collapse", "Eminem"},
                new String[]{"Stronger", "Kanye West"},
                new String[]{"Eye of the Tiger", "Survivor"},
                new String[]{"Hall of Fame", "The Script"},
                new String[]{"Demons", "Imagine Dragons"},
                new String[]{"Sweater Weather", "The Neighbourhood"},
                new String[]{"Dandelions", "Ruth B."},
                new String[]{"Until I Found You", "Stephen Sanchez"},
                new String[]{"Golden Hour", "JVKE"},
                new String[]{"Daylight", "David Kushner"},
                new String[]{"Save Your Tears", "The Weeknd"}
        ));

        return Collections.unmodifiableMap(catalog);
    }
}
