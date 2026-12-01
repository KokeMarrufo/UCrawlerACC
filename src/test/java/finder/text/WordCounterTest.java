package finder.text;

import finder.universities.Corpus;
import finder.portal.SearchService;
import finder.index.SearchFrequency;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class WordCounterTest {
    private final WordCounter counter=new WordCounter();

    @Test
    void countsAdjacentWholeWordsAndFoldsAccents() {
        assertEquals(3,counter.count("art ART art arts cart","art"));
        assertEquals(2,counter.count("Montréal montreal","MONTRÉAL"));
        assertEquals(2,counter.count("research/research, researchers","research"));
        assertEquals(0,counter.count("","research"));
        assertThrows(IllegalArgumentException.class,()->counter.count("text","!!!"));
        assertThrows(IllegalArgumentException.class,()->counter.count("text","two words"));
    }

    @Test
    void matchesIndependentTokenCountsForRandomInputs() {
        Random random=new Random(8547);
        String[] words={"art","arts","cart","research","RESEARCH","Montréal","the","aa","aaa"};
        String[] separators={" ",",","/","\n","--","  "};
        for(int run=0;run<100;run++){
            StringBuilder text=new StringBuilder();
            for(int i=0;i<100;i++){
                text.append(words[random.nextInt(words.length)]).append(separators[random.nextInt(separators.length)]);
            }
            for(String word:words){
                String token=Tokens.words(word).get(0);
                int expected=Collections.frequency(Tokens.words(text.toString()),token);
                assertEquals(expected,counter.count(text.toString(),word));
            }
        }
    }

    @Test
    void portalCountsAgreeWithTheIndexForEveryBundledProgram(@TempDir Path dir) {
        Corpus corpus=Corpus.load(Path.of("data"));
        SearchService search=new SearchService(corpus,new SearchFrequency(dir.resolve("history.tsv")));
        assertEquals(593,corpus.documents().size());
        for(var document:corpus.documents()){
            for(String word:List.of("research","computer","the","zzmissingzz")){
                int expected=Collections.frequency(Tokens.words(document.text()),word);
                assertEquals(expected,search.frequency(word,document.docId()).count(),document.docId());
                assertEquals(expected,corpus.index().frequency(word,document.docId()),document.docId());
            }
        }
        assertFalse(search.frequency("!!!","UTFC27E12259").ok());
        assertFalse(search.frequency("computer","missing").ok());
        assertEquals(7,search.frequency("COMPUTER","UTFC27E12259").count());
    }
}
