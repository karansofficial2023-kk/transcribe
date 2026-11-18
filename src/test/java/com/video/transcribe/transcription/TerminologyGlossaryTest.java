package com.video.transcribe.transcription;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TerminologyGlossaryTest {
    private static final String TERMS = """
        {"_about": "not an entry",
         "banana": {"preferred": "అరటిపండు", "aliases": ["బంగాళాదుంప"], "status": "approved"},
         "cushion": {"preferred": "దిండు", "aliases": ["మృదువైన కుర్చీ=>దిండు", "కుర్చీ"], "status": "approved"},
         "basket": {"preferred": "బుట్ట", "aliases": ["బాక్స్"], "status": "proposed"}}
        """;

    @Test
    void approvedEntriesReplaceWrongWordsAndProposedOnesAreIgnored(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("terminology_te.json"), TERMS);
        TerminologyGlossary glossary = TerminologyGlossary.load("te", dir.toString(), "lesson");
        assertEquals("ఈ అరటిపండు పసుపు", glossary.normalize("This banana is yellow", "ఈ బంగాళాదుంప పసుపు"));
        assertEquals("ఏ బాక్స్ సరిపోతుంది", glossary.normalize("Which basket matches", "ఏ బాక్స్ సరిపోతుంది"));     // proposed: not applied here
    }

    @Test
    void anExactWrongToRightAliasIsReplacedAsWritten(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("terminology_te.json"), TERMS);
        TerminologyGlossary glossary = TerminologyGlossary.load("te", dir.toString(), "lesson");
        assertEquals("ఒక పసుపు దిండు", glossary.normalize("a yellow cushion", "ఒక పసుపు మృదువైన కుర్చీ"));
        assertEquals("ఒక పసుపు దిండు", glossary.normalize("a yellow cushion", "ఒక పసుపు కుర్చీ"));
    }

    @Test
    void aTermThatTheEnglishLineDoesNotUseChangesNothing(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("terminology_te.json"), TERMS);
        TerminologyGlossary glossary = TerminologyGlossary.load("te", dir.toString(), "lesson");
        assertEquals("బంగాళాదుంప కూర", glossary.normalize("Potato curry", "బంగాళాదుంప కూర"));
    }
}
