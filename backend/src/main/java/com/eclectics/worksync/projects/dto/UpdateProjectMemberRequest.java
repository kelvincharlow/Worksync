package com.eclectics.worksync.projects.dto;

import com.eclectics.worksync.projects.entity.*;
import java.util.HashSet;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

@JsonDeserialize(using=UpdateProjectMemberRequest.Parser.class)
public record UpdateProjectMemberRequest(ProjectRole role, ProjectResponsibility responsibility) {
    public void validate() {
        if(role==null || (role==ProjectRole.MEMBER ? responsibility==null : responsibility!=null))
            throw new IllegalArgumentException("Invalid role/responsibility combination");
    }
    public static class Parser extends ValueDeserializer<UpdateProjectMemberRequest> {
        @Override public UpdateProjectMemberRequest deserialize(JsonParser p,DeserializationContext c) {
            if(!p.hasToken(JsonToken.START_OBJECT))return (UpdateProjectMemberRequest)c.handleUnexpectedToken(UpdateProjectMemberRequest.class,p);
            var fields=new HashSet<String>();ProjectRole role=null;ProjectResponsibility responsibility=null;
            try {
                while(p.nextToken()!=JsonToken.END_OBJECT){
                    if(!p.hasToken(JsonToken.PROPERTY_NAME))return c.reportInputMismatch(UpdateProjectMemberRequest.class,"Invalid member update");
                    String field=p.currentName();if(!fields.add(field))return c.reportInputMismatch(UpdateProjectMemberRequest.class,"Duplicate member property");
                    var token=p.nextToken();
                    if(field.equals("role")) {if(token!=JsonToken.VALUE_STRING)return c.reportInputMismatch(UpdateProjectMemberRequest.class,"Invalid project role");role=ProjectRole.valueOf(p.getString());}
                    else if(field.equals("responsibility")) {if(token==JsonToken.VALUE_NULL)responsibility=null;else if(token==JsonToken.VALUE_STRING)responsibility=ProjectResponsibility.valueOf(p.getString());else return c.reportInputMismatch(UpdateProjectMemberRequest.class,"Invalid project responsibility");}
                    else return c.reportInputMismatch(UpdateProjectMemberRequest.class,"Unknown member property");
                }
                var result=new UpdateProjectMemberRequest(role,responsibility);result.validate();return result;
            }catch(IllegalArgumentException invalid){return c.reportInputMismatch(UpdateProjectMemberRequest.class,"Invalid member update");}
        }
    }
}
