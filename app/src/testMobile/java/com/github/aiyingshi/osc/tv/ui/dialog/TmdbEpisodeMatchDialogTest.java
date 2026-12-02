package com.github.aiyingshi.osc.tv.ui.dialog;
import com.github.aiyingshi.osc.tv.bean.TmdbEpisode;
import org.junit.Test;
import static org.junit.Assert.*;
public class TmdbEpisodeMatchDialogTest {
 @Test public void onlyRealRowsAreSelectable() { assertFalse(TmdbEpisodeMatchDialog.validRow(null,1)); assertFalse(TmdbEpisodeMatchDialog.validRow(new TmdbEpisode(0,"","","","",0,0,0,1),1)); assertTrue(TmdbEpisodeMatchDialog.validRow(new TmdbEpisode(3,"title","","","",0,0,0,2),2)); }
 @Test public void staleSameMediaCannotReuseSession() {
  com.github.aiyingshi.osc.tv.bean.TmdbItem old=new com.github.aiyingshi.osc.tv.bean.TmdbItem(1,"tv","","","","","");
  com.github.aiyingshi.osc.tv.bean.TmdbItem fresh=new com.github.aiyingshi.osc.tv.bean.TmdbItem(1,"tv","","","","","");
  assertFalse(TmdbEpisodeMatchDialog.sameSessionMedia(false,old,fresh));
  assertTrue(TmdbEpisodeMatchDialog.sameSessionMedia(true,old,fresh));
 }
 @Test public void unknownCountsBecomeKnownOnlyFromContiguousRealRows() {
  assertEquals(2,TmdbEpisodeMatchDialog.realEpisodeCount(java.util.List.of(
    new TmdbEpisode(1,"","","","",0,0,0,1),new TmdbEpisode(2,"","","","",0,0,0,1)),1));
  assertEquals(0,TmdbEpisodeMatchDialog.realEpisodeCount(java.util.List.of(new TmdbEpisode(3,"","","","",0,0,0,1)),1));
 }
 @Test public void canonicalSourceOrderIgnoresPlayerReverse() {
  var a=com.github.aiyingshi.osc.tv.bean.Episode.create("A","a");var b=com.github.aiyingshi.osc.tv.bean.Episode.create("B","b");var c=com.github.aiyingshi.osc.tv.bean.Episode.create("C","c");
  var reversed=new java.util.ArrayList<>(java.util.List.of(a,b,c));java.util.Collections.reverse(reversed);
  var source=TmdbEpisodeMatchDialog.canonicalSource(reversed,true);
  assertEquals(java.util.List.of(a,b,c),source);
  var targets=com.github.aiyingshi.osc.tv.ui.helper.TmdbEpisodeManualMatch.resolve(
   com.github.aiyingshi.osc.tv.ui.helper.TmdbEpisodeManualMatch.groups(source.stream().map(com.github.aiyingshi.osc.tv.bean.Episode::getName).toList()),
   java.util.List.of(new com.github.aiyingshi.osc.tv.ui.helper.TmdbEpisodeManualMatch.Anchor(1,"B",1,5,true)),java.util.Map.of(1,9));
  assertFalse(targets.containsKey(0));assertEquals(6,targets.get(2).episodeNumber());
 }
 @Test public void wrongSeasonCannotBeApplied() { assertFalse(TmdbEpisodeMatchDialog.validRow(new TmdbEpisode(3,"title","","","",0,0,0,2),1)); }
}
