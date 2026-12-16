package com.eclectics.worksync.projects.authorization;

import com.eclectics.worksync.projects.entity.ProjectAction;
import java.util.*;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;

/** Strict local parsing; no global Jackson configuration changes. */
public record PolicyRequest(long expectedRevision,boolean inherit,String name,String state,String reason,Set<ProjectPermissionGrant> grants) {
    public static PolicyRequest parse(byte[] body,Set<String> allowed){
        try{
            JsonNode root=JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build().readTree(body);
            if(root==null||!root.isObject()||root.isEmpty())throw new IllegalArgumentException();
            for(var field:root.properties())if(!allowed.contains(field.getKey())||field.getValue().isNull())throw new IllegalArgumentException();
            if(!root.has("reason")||!root.get("reason").isString())throw new IllegalArgumentException();
            long revision=0;
            if(allowed.contains("expectedRevision")){
                var n=root.get("expectedRevision");if(n==null||!n.isIntegralNumber()||!n.canConvertToLong()||n.longValue()<0)throw new IllegalArgumentException();revision=n.longValue();
            }
            boolean inherit=false;
            if(root.has("inherit")){if(!root.get("inherit").isBoolean())throw new IllegalArgumentException();inherit=root.get("inherit").booleanValue();}
            String name=text(root,"name"),state=text(root,"state");
            if(allowed.contains("state")&&state==null)throw new IllegalArgumentException();
            if(state==null)state="ENABLED";
            Set<ProjectPermissionGrant> grants=new HashSet<>();
            if(allowed.contains("grants")){
                var array=root.get("grants");if(array==null||!array.isArray()||array.size()>100)throw new IllegalArgumentException();
                for(var entry:array){
                    if(!entry.isObject()||entry.size()!=3||!entry.has("action")||!entry.has("scope")||!entry.has("authority"))throw new IllegalArgumentException();
                    var g=new ProjectPermissionGrant(ProjectAction.valueOf(required(entry,"action")),PermissionScope.valueOf(required(entry,"scope")),PermissionAuthority.valueOf(required(entry,"authority")));
                    if(!grants.add(g))throw new IllegalArgumentException();
                }
            }
            return new PolicyRequest(revision,inherit,name,state,required(root,"reason"),Set.copyOf(grants));
        }catch(RuntimeException e){throw new IllegalArgumentException("Invalid authorization request");}
    }
    private static String required(JsonNode node,String key){String v=text(node,key);if(v==null||v.isBlank()||v.length()>1000)throw new IllegalArgumentException();return v;}
    private static String text(JsonNode node,String key){var v=node.get(key);if(v==null)return null;if(!v.isString())throw new IllegalArgumentException();return v.stringValue();}
}
