package edu.utem.ftmk.model;

/**
 * TranscriptInfo is a summary of one row in the transcript table, used
 * to populate the Dashboard's transcript selection dropdown and to
 * display reel details (spec 5.3.a: reel ID, influencer handle, video
 * duration, language tag, transcript status, ground truth availability).
 */
public class TranscriptInfo {

    public int transcriptId;
    public int reelId;
    public String fileName;

    // ---- spec 5.3.a fields ----
    /** Instagram reel ID extracted from the URL, e.g. "DV7uZzBE47j". */
    public String reelIdInstagram;
    /** Influencer's Instagram handle, e.g. "khairulaming". */
    public String influencerHandle;
    /** Video duration in seconds, or null if not recorded. */
    public Integer videoDurationSeconds;
    /** "EN", "MY", or "code-switched" - null if not yet tagged. */
    public String languageTag;
    /** Whether the transcript has been human-verified against the audio;
     *  null if verification has not been recorded yet. */
    public Boolean transcriptVerified;
    /** True if ground truth has been annotated for this transcript. */
    public boolean groundTruthAvailable;

    public TranscriptInfo() {
    }

    public TranscriptInfo(int transcriptId, int reelId, String fileName) {
        this.transcriptId = transcriptId;
        this.reelId = reelId;
        this.fileName = fileName;
    }

    /** Used as the display text in the dashboard's dropdown list. */
    @Override
    public String toString() {
        return "Transcript #" + transcriptId + " — " + fileName;
    }
}
