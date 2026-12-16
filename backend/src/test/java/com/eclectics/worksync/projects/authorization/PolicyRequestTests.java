package com.eclectics.worksync.projects.authorization;

import java.util.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class PolicyRequestTests {
    @ParameterizedTest @ValueSource(strings={"{}","[]","null","{\"reason\":\"x\",\"expectedRevision\":0,\"grants\":null}","{\"reason\":\"x\",\"expectedRevision\":true,\"grants\":[]}","{\"reason\":\"x\",\"expectedRevision\":0.5,\"grants\":[]}","{\"reason\":\"x\",\"expectedRevision\":-1,\"grants\":[]}","{\"reason\":\"x\",\"expectedRevision\":0,\"grants\":[],\"inherit\":null}","{\"reason\":\"x\",\"reason\":\"y\",\"expectedRevision\":0,\"grants\":[]}","{\"reason\":\"x\",\"expectedRevision\":0,\"grants\":[],\"extra\":1}","{\"reason\":\"x\",\"expectedRevision\":0,\"grants\":[]} {}"})
    void rejectsMalformedLocalPolicyRequests(String json){assertThatThrownBy(()->PolicyRequest.parse(json.getBytes(StandardCharsets.UTF_8),Set.of("reason","expectedRevision","grants","inherit"))).isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid authorization request");}
    @Test void rejectsNumericEnumsUnknownNestedFieldsAndDuplicateGrants(){
        for(String grant:List.of("{\"action\":1,\"scope\":\"PROJECT\",\"authority\":\"EXERCISE\"}","{\"action\":\"TRIAGE_BUG\",\"scope\":\"TEAM\",\"authority\":\"EXERCISE\"}","{\"action\":\"TRIAGE_BUG\",\"scope\":\"PROJECT\",\"authority\":\"EXERCISE\",\"extra\":true}")){
            var json="{\"reason\":\"x\",\"expectedRevision\":0,\"grants\":["+grant+"]}";assertThatThrownBy(()->PolicyRequest.parse(json.getBytes(StandardCharsets.UTF_8),Set.of("reason","expectedRevision","grants"))).isInstanceOf(IllegalArgumentException.class);
        }
        String grant="{\"action\":\"TRIAGE_BUG\",\"scope\":\"PROJECT\",\"authority\":\"EXERCISE\"}";String json="{\"reason\":\"x\",\"expectedRevision\":0,\"grants\":["+grant+","+grant+"]}";
        assertThatThrownBy(()->PolicyRequest.parse(json.getBytes(StandardCharsets.UTF_8),Set.of("reason","expectedRevision","grants"))).isInstanceOf(IllegalArgumentException.class);
    }
}
