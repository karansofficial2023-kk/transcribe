package com.video.transcribe.scene;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Final invariant check before storyboard JSON or DOCX is written. */
public final class StoryboardQualityGate {
    private static final String LABEL_STYLE = "high_contrast_box; dark_text; light_background; "
        + "thin_colored_border; colored_target_dot; 3px_leader_line; sans_serif; 28px_minimum_font; avoid_subject; "
        + "avoid_title_area; avoid_subtitle_area; avoid_logo_area";
    private static final String PENDING_COORDINATES = "COORDINATES_PENDING_APPROVED_IMAGE";
    private static final String BLOCK_FINAL_RENDER = "BLOCK_FINAL_RENDER_UNTIL_LABEL_COORDINATES_ARE_VERIFIED";
    private static final String SUBTITLE_STYLE = "bottom_band; band_color=black; band_opacity=0.55; "
        + "text_color=white; font_size=42; max_lines=2; align=center; "
        + "horizontal_margin=120; bottom_margin=55";
    private static final List<String> VISUAL_TYPES = List.of(
        "title_card", "realistic_image", "realistic_labeled_image",
        "realistic_background_with_labels", "diagram_overlay", "process_steps",
        "split_screen", "short_motion_clip", "graph", "circuit",
        "math_animation", "mermaid_diagram");
    private static final String NUMBER = "(0(?:\\.\\d+)?|1(?:\\.0+)?)";
    private static final Pattern NUMERIC_TARGET = Pattern.compile(
        "target=\\(\\s*" + NUMBER + "\\s*,\\s*" + NUMBER + "\\s*\\)",
        Pattern.CASE_INSENSITIVE);

    private StoryboardQualityGate() {
    }

    public static void validate(StoryboardDocument storyboard) {
        List<String> issues = inspect(storyboard);
        if (!issues.isEmpty()) {
            throw new IllegalStateException(String.join(" | ", issues));
        }
    }

    /** Return every production-contract defect so callers can repair rows in one pass. */
    public static List<String> inspect(StoryboardDocument storyboard) {
        List<String> issues = new ArrayList<>();
        if (storyboard == null || storyboard.getScenes() == null) {
            return List.of("Storyboard is empty");
        }
        int titleCards = 0;
        boolean firstShot = true;
        for (Scene scene : storyboard.getScenes()) {
            if (scene.getSegments() == null) continue;
            for (SceneSegment segment : scene.getSegments()) {
                try {
                    validateSegment(scene, segment);
                } catch (IllegalStateException error) {
                    issues.add(error.getMessage());
                }
                if ("title_card".equals(segment.getVisualType())) {
                    titleCards++;
                    if (!firstShot) {
                        issues.add("title_card is allowed only for the first shot");
                    }
                }
                firstShot = false;
            }
        }
        if (titleCards != 1) {
            issues.add("Storyboard must contain exactly one opening title_card");
        }
        SceneSegment first = storyboard.getScenes().stream()
            .filter(scene -> scene.getSegments() != null && !scene.getSegments().isEmpty())
            .findFirst().map(scene -> scene.getSegments().get(0)).orElse(null);
        if (first == null) {
            issues.add("Storyboard contains no shots");
            return issues;
        }
        if (storyboard.getTitle() != null && !storyboard.getTitle().isBlank()
                && !storyboard.getTitle().equals(first.getHeading())) {
            issues.add("Opening title_card heading must equal the storyboard title");
        }
        try {
            validateVisualDiversity(storyboard);
        } catch (IllegalStateException error) {
            issues.add(error.getMessage());
        }
        try {
            validateSourceCoverage(storyboard);
        } catch (IllegalStateException error) {
            issues.add(error.getMessage());
        }
        return issues;
    }

    private static void validateVisualDiversity(StoryboardDocument storyboard) {
        int contentShots = 0;
        Set<String> visualTypes = new LinkedHashSet<>();
        for (Scene scene : storyboard.getScenes()) {
            if (scene.getSegments() == null) continue;
            for (SceneSegment segment : scene.getSegments()) {
                if ("title_card".equals(segment.getVisualType())) continue;
                contentShots++;
                visualTypes.add(segment.getVisualType());
            }
        }
        if (contentShots >= 6 && visualTypes.size() < 2) {
            throw new IllegalStateException(
                "Long storyboard lacks visual variety (observed=" + visualTypes
                    + "); use labels, diagrams, comparisons, processes, or short motion where educationally appropriate");
        }
    }

    private static void validateSourceCoverage(StoryboardDocument storyboard) {
        if (storyboard.getSourceText() == null || storyboard.getSourceText().isBlank()) return;
        List<String> expected = splitSentences(storyboard.getSourceText());
        List<String> sceneNarration = new ArrayList<>();
        List<String> segmentSentences = new ArrayList<>();
        for (Scene scene : storyboard.getScenes()) {
            sceneNarration.addAll(splitSentences(scene.getNarration()));
            if (scene.getSegments() == null) continue;
            for (SceneSegment segment : scene.getSegments()) {
                segmentSentences.add(segment.getSentence() == null ? "" : segment.getSentence().trim());
            }
        }
        if (!expected.equals(sceneNarration)) {
            throw new IllegalStateException("Storyboard scene narration does not exactly preserve source sentence coverage and order");
        }
        if (!expected.equals(segmentSentences)) {
            throw new IllegalStateException("Storyboard segments do not exactly preserve source sentence coverage and order");
        }
    }

    private static List<String> splitSentences(String text) {
        if (text == null || text.isBlank()) return List.of();
        String normalized = text.replaceAll("[\\r\\n]+", " ").replaceAll("\\s+", " ").trim();
        List<String> result = new ArrayList<>();
        for (String value : normalized.split("(?<=[.!?\\u0964\\u06D4\\u061F])\\s+")) {
            if (!value.isBlank()) result.add(value.trim());
        }
        return result.isEmpty() ? List.of(normalized) : result;
    }

    /** A mathematical ellipsis continues a list ("2, 5, 8, 11, ..." or "1, 2, ..., n"); any other "..." marks text that was cut off. */
    static boolean isTruncated(String subtitle) {
        if (subtitle == null) return false;
        subtitle = subtitle.replace("…", "...");
        if (!subtitle.contains("...")) return false;
        String withoutMathEllipsis = subtitle.replaceAll("(?:\\d+[a-zA-Z]?|\\b[a-zA-Z]\\b|[)\\]])\\s*,\\s*\\.\\.\\.", "");
        return withoutMathEllipsis.contains("...");
    }

    private static void validateSegment(Scene scene, SceneSegment segment) {
        List<String> labels = segment.getLabels() == null ? List.of() : segment.getLabels();
        List<String> placements = segment.getLabelPlacements() == null
            ? List.of() : segment.getLabelPlacements();
        String id = scene.getSceneNumber() + "." + segment.getSegmentNumber();

        if (!VISUAL_TYPES.contains(segment.getVisualType())) {
            throw new IllegalStateException("Storyboard row " + id
                + " has unsupported visual_type: " + segment.getVisualType());
        }
        if (!SUBTITLE_STYLE.equals(segment.getSubtitleStyle()) && !"primary_karaoke".equals(segment.getSubtitleStyle())) {
            throw new IllegalStateException("Storyboard row " + id + " has non-standard subtitle style");
        }
        boolean titleCard = "title_card".equals(segment.getVisualType());
        if (!titleCard) {
            rejectContentShotTitleCardWording(segment, id);
            if (segment.getHeading() == null || segment.getHeading().isBlank()) {
                throw new IllegalStateException("Storyboard row " + id
                    + " must have a concise Shot heading");
            }
            if (segment.getSubtitle() == null || segment.getSubtitle().isBlank() || isTruncated(segment.getSubtitle())) {
                throw new IllegalStateException("Storyboard row " + id + " has an incomplete subtitle");
            }
        }
        if (segment.getMotion() == null || segment.getMotion().isBlank()) {
            throw new IllegalStateException("Storyboard row " + id + " has no motion instruction");
        }
        validateAssetPath(segment, id);
        rejectReplacementCharacters(segment, id);
        if (requiresImagePrompt(segment)) {
            if (!hasSpecificImageRequirement(segment.getVisualSubject())) {
                throw new IllegalStateException("Storyboard row " + id
                    + " lacks a specific image requirement");
            }
            if (looksTruncated(segment.getVisualSubject())) {
                throw new IllegalStateException("Storyboard row " + id
                    + " has a truncated image requirement");
            }
            if (!hasCleanImageContract(segment.getComfyPrompt())
                    || (!hasPremiumStillContract(segment.getComfyPrompt()) && !hasPrimaryGradeStillContract(segment.getComfyPrompt()))) {
                throw new IllegalStateException("Storyboard row " + id
                    + " has an unsafe or low-detail image prompt");
            }
            if (looksTruncated(segment.getComfyPrompt())) {
                throw new IllegalStateException("Storyboard row " + id
                    + " has a truncated image prompt");
            }
        }
        if (segment.getComfyPrompt() != null && !segment.getComfyPrompt().isBlank()
                && (!hasCleanImageContract(segment.getComfyPrompt())
                    || containsGenericPrompt(segment.getComfyPrompt()))) {
            throw new IllegalStateException("Storyboard row " + id + " has a generic image prompt");
        }
        if (hasUnsupportedCoverageClaim(segment)) {
            throw new IllegalStateException("Storyboard row " + id
                + " contains a cross-topic or unsupported review claim");
        }

        if (StoryboardRules.requiresFormulaRenderer(segment)) {
            if (!"formula".equals(segment.getTemplate())
                    || !"process_steps".equals(segment.getVisualType())
                    || !"animation".equals(segment.getMediaType())
                    || !"local_animation".equals(segment.getMotionType())
                    || !"manim".equals(segment.getTool())
                    || segment.getFormulaLines() == null || segment.getFormulaLines().isEmpty()
                    || segment.getShot() != null || segment.getLtxShot() != null) {
                throw new IllegalStateException("Storyboard row " + id
                    + " contains formula content without the deterministic Manim contract"
                    + " [template=" + segment.getTemplate()
                    + ", visualType=" + segment.getVisualType()
                    + ", mediaType=" + segment.getMediaType()
                    + ", motionType=" + segment.getMotionType()
                    + ", tool=" + segment.getTool()
                    + ", formulaLines=" + (segment.getFormulaLines() == null
                        ? 0 : segment.getFormulaLines().size())
                    + ", movingShot=" + (segment.getShot() != null || segment.getLtxShot() != null)
                    + "]");
            }
        }
        if ("formula".equals(segment.getTemplate())
                && (segment.getFormulaLines() == null || segment.getFormulaLines().isEmpty())) {
            throw new IllegalStateException("Storyboard row " + id
                + " declares a formula shot but has no exact formula lines");
        }
        if ("process_steps".equals(segment.getVisualType())
                && !"formula".equals(segment.getTemplate())
                && (segment.getSteps() == null || segment.getSteps().size() < 2)) {
            throw new IllegalStateException("Storyboard row " + id
                + " declares process_steps but lacks at least two ordered teaching steps");
        }
        if ("split_screen".equals(segment.getVisualType())
                && (segment.getColumns() == null || segment.getColumns().size() < 2)) {
            throw new IllegalStateException("Storyboard row " + id
                + " declares split_screen but lacks two comparison columns");
        }

        if (labels.isEmpty()) {
            if (declaresLabeledVisual(segment)) {
                throw new IllegalStateException("Storyboard row " + id
                    + " declares a labeled visual but has no labels");
            }
            if (!placements.isEmpty()) {
                throw new IllegalStateException("Storyboard row " + id
                    + " has label placements without labels");
            }
            if (segment.getMotion() != null
                    && containsLabelOnlyMotion(segment.getMotion())) {
                throw new IllegalStateException("Storyboard row " + id
                    + " requests label animation with an empty label list");
            }
            return;
        }

        if ("short_motion_clip".equals(segment.getVisualType())
                || "video_broll".equals(segment.getTemplate())) {
            throw new IllegalStateException("Storyboard row " + id
                + " places scientific labels on moving footage");
        }

        if (!supportsLabels(segment)) {
            throw new IllegalStateException("Storyboard row " + id
                + " uses labels with a visual type that cannot support stable overlays");
        }
        if (placements.size() != labels.size()) {
            throw new IllegalStateException("Storyboard row " + id
                + " must have exactly one placement per label");
        }
        if (!LABEL_STYLE.equals(segment.getLabelStyle())) {
            throw new IllegalStateException("Storyboard row " + id + " has non-standard label style");
        }
        if (segment.getMotion() == null
                || !segment.getMotion().toLowerCase(Locale.ROOT).contains("arrow_draw_then_label_fade")) {
            throw new IllegalStateException("Storyboard row " + id + " lacks labeled reveal motion");
        }
        double minimumDuration = Math.max(segment.getEstimatedNarrationSeconds(), labels.size() + 3.0);
        if (segment.getRecommendedClipSeconds() + 0.001 < minimumDuration) {
            throw new IllegalStateException("Storyboard row " + id + " is too short for its labels");
        }
        for (String label : labels) {
            if (label == null || label.isBlank()) {
                throw new IllegalStateException("Storyboard row " + id + " has a blank label");
            }
            if (isTooGenericLabel(label)) {
                throw new IllegalStateException("Storyboard row " + id
                    + " has an overly generic label: " + label);
            }
            if (isCombinedLabel(label)) {
                throw new IllegalStateException("Storyboard row " + id
                    + " combines multiple targets in one label: " + label);
            }
            String prefix = label.toLowerCase(Locale.ROOT);
            String placement = placements.stream()
                .filter(value -> value != null
                    && placementMatchesLabel(value, prefix))
                .findFirst().orElseThrow(() -> new IllegalStateException(
                    "Storyboard row " + id + " has no placement for label " + label));
            boolean reviewedAsset = segment.getAssetPath() != null && !segment.getAssetPath().isBlank();
            boolean numeric = NUMERIC_TARGET.matcher(placement).find();
            boolean pending = placement.contains(PENDING_COORDINATES);
            if (reviewedAsset && (!numeric || pending)) {
                throw new IllegalStateException("Storyboard row " + id
                    + " lacks manually measured coordinates for reviewed label " + label);
            }
            if (!reviewedAsset && (!pending || numeric)) {
                throw new IllegalStateException("Storyboard row " + id
                    + " must mark unapproved label coordinates as pending for " + label);
            }
            if (!hasSpecificTargetDescription(placement, label)) {
                throw new IllegalStateException("Storyboard row " + id
                    + " has no specific target description for label " + label);
            }
        }
        if ((segment.getAssetPath() == null || segment.getAssetPath().isBlank())
                && !joinNotes(segment).contains(BLOCK_FINAL_RENDER)) {
            throw new IllegalStateException("Storyboard row " + id
                + " must block final rendering until label coordinates are verified");
        }
    }

    private static void validateAssetPath(SceneSegment segment, String id) {
        String value = segment.getAssetPath();
        if (value == null || value.isBlank()) return;
        try {
            Path path = Path.of(value);
            if (path.isAbsolute() && Files.isRegularFile(path)) return;
        } catch (InvalidPathException ignored) {
            // Report a single stable validation error below.
        }
        throw new IllegalStateException("Storyboard row " + id
            + " references an asset_path that is not a locked existing file");
    }

    private static void rejectContentShotTitleCardWording(SceneSegment segment, String id) {
        String productionText = String.join(" ", List.of(
            safe(segment.getVisualSubject()), safe(segment.getComfyPrompt()),
            safe(segment.getVisualAnimation()), safe(segment.getLocalAnimation()),
            safe(segment.getCoverageNotes()), safe(segment.getMotion()),
            safe(segment.getSubtitle()))).toLowerCase(Locale.ROOT);
        if (productionText.contains("title card") || productionText.contains("card with the text")) {
            throw new IllegalStateException("Storyboard row " + id
                + " contains title-card wording in a content shot");
        }
    }

    private static void rejectReplacementCharacters(SceneSegment segment, String id) {
        for (String value : List.of(
                safe(segment.getSentence()), safe(segment.getHeading()), safe(segment.getVisualSubject()),
                safe(segment.getComfyPrompt()), safe(segment.getSubtitle()), safe(segment.getMotion()))) {
            if (value.indexOf('\uFFFD') >= 0) {
                throw new IllegalStateException("Storyboard row " + id
                    + " contains a Unicode replacement character");
            }
        }
    }

    private static boolean containsLabelOnlyMotion(String motion) {
        String value = motion.toLowerCase(Locale.ROOT);
        return value.contains("arrow_draw_then_label_fade")
            || value.contains("label_reveal")
            || value.contains("reveal_in_list_order")
            || value.contains("keep_previous_labels_visible")
            || value.contains("completed_frame_hold");
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static boolean placementMatchesLabel(String placement, String lowerLabel) {
        String value = placement.toLowerCase(Locale.ROOT).trim();
        if (!value.startsWith(lowerLabel)) return false;
        String remainder = value.substring(lowerLabel.length()).trim();
        return remainder.startsWith("|") || remainder.startsWith(":");
    }

    private static boolean containsGenericPrompt(String prompt) {
        if (prompt == null || prompt.isBlank()) return false;
        String value = prompt.toLowerCase(Locale.ROOT);
        return value.contains("show the exact narrated concept")
            || value.contains("curriculum-accurate visual directly illustrating")
            || value.contains("main lesson concept")
            || value.contains("based only on the approved narration sentence")
            || value.contains("approved narration sentence")
            || value.contains("topic-specific composition")
            || value.contains("approved lesson subject")
            || value.contains("relevant educational visual")
            || value.contains("generic educational image")
            || value.contains("suitable background image")
            || value.contains("whose exact subject and visible action are stated")
            || value.contains("use the named objects, structures, stages")
            || value.contains("this narration sentence");
    }

    private static boolean requiresImagePrompt(SceneSegment segment) {
        if (segment.getAssetPath() != null && !segment.getAssetPath().isBlank()) return false;
        return List.of("title_card", "realistic_image", "realistic_labeled_image",
            "realistic_background_with_labels").contains(segment.getVisualType());
    }

    private static boolean hasCleanImageContract(String prompt) {
        if (prompt == null) return false;
        String value = prompt.toLowerCase(Locale.ROOT);
        return value.contains("1920x1080")
            && value.contains("no generated text")
            && value.contains("no embedded text")
            && value.contains("no generated labels")
            && value.contains("no generated arrows")
            && value.contains("no captions")
            && value.contains("no watermark")
            && value.contains("no logo")
            && value.contains("no border")
            && value.contains("no ui")
            && value.contains("no duplicated or malformed objects")
            && value.contains("no slide or presentation-card layout");
    }

    private static boolean hasPrimaryGradeStillContract(String prompt) {
        if (prompt == null) return false;
        String value = prompt.toLowerCase(Locale.ROOT);
        return value.contains("storybook illustration")
            || (value.contains("children educational") && value.contains("cartoon"));
    }

    private static boolean hasPremiumStillContract(String prompt) {
        if (prompt == null) return false;
        String value = prompt.toLowerCase(Locale.ROOT);
        return value.contains("full-frame visual coverage")
            && value.contains("foreground-background separation")
            && value.contains("camera distance and angle")
            // PREMIUM_STILL_CONTRACT says "authentic laboratory or studio lighting" since b82ccaf; older storyboards say "controlled realistic lighting"
            && (value.contains("controlled realistic lighting") || value.contains("authentic laboratory or studio lighting"))
            && value.contains("stable professional composition")
            && value.contains("safe margins for renderer overlays");
    }

    private static boolean hasSpecificImageRequirement(String requirement) {
        if (requirement == null) return false;
        String value = requirement.trim().toLowerCase(Locale.ROOT);
        if (value.length() < 48) return false;
        return !value.contains("show the concept")
            && !value.contains("exact narrated concept")
            && !value.contains("approved lesson subject")
            && !value.contains("topic-specific composition")
            && !value.contains("relevant educational visual")
            && !value.contains("suitable background image")
            && !value.contains("whose exact subject and visible action are stated")
            && !value.contains("this approved narration")
            && !value.contains("this narration sentence");
    }

    private static boolean looksTruncated(String value) {
        if (value == null || value.isBlank()) return true;
        String clean = value.replaceAll("[\\r\\n]+", " ").replaceAll("\\s+", " ").trim();
        if (isTruncated(clean)) return true;       // a sequence continued with "..." ("2, 5, 8, ...") is mathematics, not cut-off text
        String tail = clean.replaceAll("[,:;-]+$", "").trim().toLowerCase(Locale.ROOT);
        return tail.matches(".*\\b(?:and|or|but|because|while|when|with|from|into|of|the|a|an|to|for|in|on|by)$");
    }

    private static boolean hasUnsupportedCoverageClaim(SceneSegment segment) {
        String notes = safe(segment.getCoverageNotes());
        if (notes.isBlank()) return false;
        for (String clause : notes.split("(?<=[.!?\\u0964\\u06D4\\u061F])\\s+|\\s*;\\s*")) {
            String clean = clause.trim();
            if (!clean.matches("(?i)^(?:the image|this image|the visual|this visual)\\s+(?:shows|covers|depicts|demonstrates).*$")) {
                continue;
            }
            if (!hasMeaningfulOverlap(segment.getSentence(), clean)) return true;
        }
        return false;
    }

    private static boolean hasMeaningfulOverlap(String first, String second) {
        Set<String> left = significantWords(first);
        Set<String> right = significantWords(second);
        left.retainAll(right);
        return !left.isEmpty();
    }

    private static Set<String> significantWords(String value) {
        Set<String> result = new LinkedHashSet<>();
        if (value == null) return result;
        Set<String> ignored = Set.of(
            "this", "that", "with", "from", "into", "about", "image", "visual",
            "shows", "covers", "depicts", "demonstrates", "lesson", "video"
        );
        for (String token : value.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}]+")) {
            if (token.length() >= 3 && !ignored.contains(token)) result.add(token);
        }
        return result;
    }

    private static boolean hasSpecificTargetDescription(String placement, String label) {
        String[] pipeParts = placement.split("\\|", -1);
        if (pipeParts.length >= 3) {
            String description = pipeParts[1].trim();
            return description.length() >= 8
                && !description.equalsIgnoreCase(label)
                && !description.matches("(?i).*(object|thing|area|detail).*" );
        }
        var matcher = Pattern.compile("(?i)target_description=([^;]+)").matcher(placement);
        if (!matcher.find()) return false;
        String description = matcher.group(1).trim();
        return description.length() >= 8
            && !description.equalsIgnoreCase(label)
            && !description.equalsIgnoreCase("exact visible " + label)
            && !description.matches("(?i).*(object|thing|area|detail).*" );
    }

    private static boolean isTooGenericLabel(String label) {
        String value = label.toLowerCase(Locale.ROOT).trim();
        return List.of("part", "component", "structure", "object", "item", "area",
            "thing", "detail").contains(value);
    }

    private static boolean isCombinedLabel(String label) {
        String value = label.toLowerCase(Locale.ROOT).trim();
        return value.matches(".*[,;/|\\n].*") || value.matches(".*\\s+(?:and|&)\\s+.*");
    }

    private static boolean declaresLabeledVisual(SceneSegment segment) {
        return "labeled_image".equals(segment.getTemplate())
            || "realistic_labeled_image".equals(segment.getVisualType())
            || "realistic_background_with_labels".equals(segment.getVisualType())
            || "photo_with_labels".equals(segment.getMediaType())
            || "animation_with_labels".equals(segment.getMediaType());
    }

    private static boolean supportsLabels(SceneSegment segment) {
        return declaresLabeledVisual(segment)
            || "process_steps".equals(segment.getVisualType())
            || "diagram_overlay".equals(segment.getVisualType())
            || "split_screen".equals(segment.getVisualType());
    }

    private static String joinNotes(SceneSegment segment) {
        return safe(segment.getCoverageNotes()) + " " + safe(segment.getAssetQualityNotes());
    }
}
