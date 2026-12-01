package finder.text;

import java.util.List;

// Peng Guo: count whole words with Boyer-Moore's bad-character rule.
public final class WordCounter {
    public int count(String source,String target) {
        List<String> words=Tokens.words(target);
        if(words.size()!=1){
            throw new IllegalArgumentException("Enter one word to count.");
        }
        // Use the same word boundaries and accent folding as the shared index.
        String text=" "+String.join(" ",Tokens.words(source))+" ";
        String pattern=" "+words.get(0)+" ";
        int[] last=new int[128];
        int i,j,shift;
        for(i=0;i<last.length;i++){
            last[i]=-1;
        }
        for(i=0;i<pattern.length();i++){
            last[pattern.charAt(i)]=i;
        }
        int start=0,count=0;
        while(start<=text.length()-pattern.length()){
            j=pattern.length()-1;
            while(j>=0 && pattern.charAt(j)==text.charAt(start+j)){
                j--;
            }
            if(j<0){
                count++;
                // Adjacent words share a space, so move by one after a match.
                start++;
            }
            else{
                shift=j-last[text.charAt(start+j)];
                if(shift<1){
                    shift=1;
                }
                start+=shift;
            }
        }
        return count;
    }
}
