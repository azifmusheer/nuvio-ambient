package com.nuvio.trailersaver;

public class TrailerItem {
    public final String id;
    public final String type; // "movie" or "series"
    public final String title;
    public final String year;
    public final String genres;
    public final String imdbRating;
    public final String logoUrl;
    public final String backdropUrl;
    public final String youtubeId;

    public TrailerItem(
            String id,
            String type,
            String title,
            String year,
            String genres,
            String imdbRating,
            String logoUrl,
            String backdropUrl,
            String youtubeId) {
        this.id = id != null ? id : "";
        this.type = (type != null && !type.isEmpty()) ? type : "movie";
        this.title = title != null ? title : "";
        this.year = year != null ? year : "";
        this.genres = genres != null ? genres : "";
        this.imdbRating = imdbRating != null ? imdbRating.trim() : "";
        this.logoUrl = logoUrl != null ? logoUrl.trim() : "";
        this.backdropUrl = backdropUrl != null ? backdropUrl : "";
        this.youtubeId = youtubeId != null ? youtubeId : "";
    }

    public String getSubtitle() {
        StringBuilder sb = new StringBuilder();
        if (!year.isEmpty()) {
            sb.append(year);
        }
        if (!genres.isEmpty()) {
            if (sb.length() > 0) sb.append("  •  ");
            sb.append(genres);
        }
        return sb.toString();
    }
}
