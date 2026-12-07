package com.eclectics.worksync.projects.dto;
import com.eclectics.worksync.projects.entity.*;
import java.util.*;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;
/** Streaming DTO-local parsing rejects duplicate keys before a JSON tree could discard them. */
@JsonDeserialize(using=UpdateProjectPreferenceRequest.Parser.class)
public record UpdateProjectPreferenceRequest(PreferenceView preferredView,PreferenceLandingPage landingPage,
 ProjectPreferenceFilters filters,PreferenceSort sort,PreferenceGroup groupBy,PreferenceCardPalette cardPalette,PreferenceDensity density) {
 public UpdateProjectPreferenceRequest(PreferenceView view,PreferenceLandingPage landing,ProjectPreferenceFilters filters,PreferenceSort sort,PreferenceGroup group){this(view,landing,filters,sort,group,null,null);}

 public UpdateProjectPreferenceRequest {
  if(preferredView==null&&landingPage==null&&filters==null&&sort==null&&groupBy==null&&cardPalette==null&&density==null)throw new IllegalArgumentException("Empty preference patch");
  if(filters!=null)filters.validate();
 }
 public static class Parser extends ValueDeserializer<UpdateProjectPreferenceRequest> {
  private static Map<String,Object> object(JsonParser p,boolean filters){
   if(!p.hasToken(JsonToken.START_OBJECT))throw new IllegalArgumentException("Preference object required");
   Map<String,Object> values=new HashMap<>();
   while(p.nextToken()!=JsonToken.END_OBJECT){
    if(!p.hasToken(JsonToken.PROPERTY_NAME))throw new IllegalArgumentException("Invalid preference property");
    String key=p.currentName();
    if(values.containsKey(key))throw new IllegalArgumentException("Duplicate preference property");
    p.nextToken(); Object value;
    if(!filters&&key.equals("filters"))value=object(p,true);
    else if(filters&&key.equals("assignedToMe")){
     if(!p.hasToken(JsonToken.VALUE_TRUE)&&!p.hasToken(JsonToken.VALUE_FALSE))throw new IllegalArgumentException("Boolean required");
     value=p.hasToken(JsonToken.VALUE_TRUE);
    }else{
     Set<String> allowed=filters?Set.of("type","status","bugStatus","priority"):Set.of("preferredView","landingPage","sort","groupBy","cardPalette","density");
     if(!allowed.contains(key)||!p.hasToken(JsonToken.VALUE_STRING))throw new IllegalArgumentException("Invalid preference field");
     value=p.getString();
    }
    values.put(key,value);
   }
   return values;
  }
  private static <E extends Enum<E>> E value(Map<String,Object> m,String key,Class<E> type){return m.containsKey(key)?Enum.valueOf(type,(String)m.get(key)):null;}
  @Override @SuppressWarnings("unchecked") public UpdateProjectPreferenceRequest deserialize(JsonParser p,DeserializationContext c){
   var m=object(p,false);ProjectPreferenceFilters f=null;
   if(m.containsKey("filters")){var v=(Map<String,Object>)m.get("filters");f=new ProjectPreferenceFilters(value(v,"type",PreferenceWorkType.class),value(v,"status",PreferenceWorkStatus.class),value(v,"bugStatus",PreferenceBugStatus.class),value(v,"priority",PreferencePriority.class),(Boolean)v.get("assignedToMe"));}
   return new UpdateProjectPreferenceRequest(value(m,"preferredView",PreferenceView.class),value(m,"landingPage",PreferenceLandingPage.class),f,value(m,"sort",PreferenceSort.class),value(m,"groupBy",PreferenceGroup.class),value(m,"cardPalette",PreferenceCardPalette.class),value(m,"density",PreferenceDensity.class));
  }
 }
}
