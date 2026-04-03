import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.json.jackson2.JacksonFactory;
import com.google.api.client.util.DateTime;
import com.google.api.services.youtube.YouTube;
import com.google.api.services.youtube.model.*;

import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class TrendScraper {
    private static final String API_KEY_ENV = "YOUTUBE_API_KEY";

    public static void main(String[] args) {
        String apiKey = resolveApiKey();
        if (apiKey == null || apiKey.trim().isEmpty()) {
            System.out.println("Missing API key. Set YOUTUBE_API_KEY or add it to a local .env file.");
            return;
        }

        Scanner scanner = new Scanner(System.in);

        System.out.print("Enter your niche search term (e.g., kpop demon hunters): ");
        String query = scanner.nextLine();

        System.out.print("Look for videos posted within how many days? (e.g., 31): ");
        int days = scanner.nextInt();

        try {
            YouTube youtubeService = new YouTube.Builder(
                    GoogleNetHttpTransport.newTrustedTransport(),
                    JacksonFactory.getDefaultInstance(),
                    null)
                    .setApplicationName("Viral-Outlier-Scraper")
                    .build();

            long cutoffMillis = System.currentTimeMillis() - (days * 24L * 60L * 60L * 1000L);
            DateTime publishedAfter = new DateTime(cutoffMillis);

            System.out.println("Searching YouTube...");
            YouTube.Search.List searchRequest = youtubeService.search()
                    .list(Collections.singletonList("snippet"));
            searchRequest.setKey(apiKey);
            searchRequest.setQ(query);
            searchRequest.setType(Collections.singletonList("video"));
            searchRequest.setPublishedAfter(publishedAfter.toStringRfc3339());
            searchRequest.setMaxResults(50L);

            SearchListResponse searchResponse = searchRequest.execute();
            List<SearchResult> searchResults = searchResponse.getItems();

            if (searchResults == null || searchResults.isEmpty()) {
                System.out.println("No videos found.");
                return;
            }

            List<String> videoIds = new ArrayList<>();
            Set<String> channelIds = new HashSet<>();
            for (SearchResult result : searchResults) {
                videoIds.add(result.getId().getVideoId());
                channelIds.add(result.getSnippet().getChannelId());
            }

            YouTube.Videos.List videoRequest = youtubeService.videos()
                    .list(Arrays.asList("snippet", "statistics"));
            videoRequest.setKey(apiKey);
            videoRequest.setId(videoIds);
            VideoListResponse videoResponse = videoRequest.execute();

            YouTube.Channels.List channelRequest = youtubeService.channels()
                    .list(Collections.singletonList("statistics"));
            channelRequest.setKey(apiKey);
            channelRequest.setId(new ArrayList<>(channelIds));
            ChannelListResponse channelResponse = channelRequest.execute();

            Map<String, Long> channelSubMap = new HashMap<>();
            for (Channel channel : channelResponse.getItems()) {
                channelSubMap.put(channel.getId(), channel.getStatistics().getSubscriberCount().longValue());
            }

            exportToCSV(videoResponse.getItems(), channelSubMap, "Trending_Edits.csv");

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static String resolveApiKey() {
        String envValue = System.getenv(API_KEY_ENV);
        if (envValue != null && !envValue.trim().isEmpty()) {
            return envValue.trim();
        }

        Path envFile = Path.of(".env");
        if (!Files.exists(envFile)) {
            return null;
        }

        try {
            List<String> lines = Files.readAllLines(envFile);
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                if (trimmed.startsWith(API_KEY_ENV + "=")) {
                    return trimmed.substring((API_KEY_ENV + "=").length()).trim();
                }
            }
        } catch (IOException ignored) {
            return null;
        }

        return null;
    }

    private static void exportToCSV(List<Video> videos, Map<String, Long> channelSubMap, String filename) throws IOException {
        try (FileWriter writer = new FileWriter(filename)) {
            writer.append("Video Title,URL,Channel Name,Views,Subscribers,Outlier Ratio (Views/Subs),Publish Date\n");

            for (Video video : videos) {
                String title = video.getSnippet().getTitle().replace(",", " ");
                String channelName = video.getSnippet().getChannelTitle().replace(",", " ");
                String url = "https://www.youtube.com/watch?v=" + video.getId();
                long views = video.getStatistics().getViewCount() != null ? video.getStatistics().getViewCount().longValue() : 0;
                String channelId = video.getSnippet().getChannelId();
                long subs = channelSubMap.getOrDefault(channelId, 1L);

                double outlierRatio = (double) views / subs;
                String publishDate = video.getSnippet().getPublishedAt().toStringRfc3339().substring(0, 10);

                writer.append(String.format("%s,%s,%s,%d,%d,%.2f,%s\n",
                        title, url, channelName, views, subs, outlierRatio, publishDate));
            }
            System.out.println("Success! Data exported to " + filename);
        }
    }
}
