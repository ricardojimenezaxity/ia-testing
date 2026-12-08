package com.axity.testevidence.api.v1;

import com.axity.testevidence.commons.evidence.*;
import com.axity.testevidence.facade.evidence.EvidenceFacade;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EvidenceControllerTest {
  EvidenceFacade facade;
  MockMvc mvc;
  UUID project=UUID.randomUUID(), id=UUID.randomUUID();
  String route;
  EvidenceView evidence;
  @BeforeEach void setup() {
    facade=mock(EvidenceFacade.class);
    mvc=MockMvcBuilders.standaloneSetup(new EvidenceController(facade)).setControllerAdvice(new EvidenceErrors()).build();
    route="/api/v1/projects/"+project+"/executions/exec/evidences";
    evidence=new EvidenceView(id,project,"exec",null,"image/png",70,"a".repeat(64),"AVAILABLE",Instant.now(),Instant.now(),null);
  }
  MockMultipartFile file() { return new MockMultipartFile("file","../../untrusted.png","image/png",new byte[]{1}); }
  @Test void newUpload201AndNoInternalFields() throws Exception {
    when(facade.receive(eq(project),eq("exec"),isNull(),eq("key"),eq("image/png"),any())).thenReturn(new EvidenceView.Receipt(evidence,true));
    mvc.perform(multipart(route).file(file()).header("Idempotency-Key","key")).andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(id.toString())).andExpect(jsonPath("$.storageKey").doesNotExist())
        .andExpect(jsonPath("$.idempotencyKey").doesNotExist()).andExpect(jsonPath("$.path").doesNotExist());
  }
  @Test void retry200() throws Exception {
    when(facade.receive(any(),any(),any(),any(),any(),any())).thenReturn(new EvidenceView.Receipt(evidence,false));
    mvc.perform(multipart(route).file(file()).header("Idempotency-Key","key")).andExpect(status().isOk());
  }
  @Test void missingHeader400() throws Exception {
    mvc.perform(multipart(route).file(file())).andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith("application/problem+json"));
  }
  @Test void missingPart400() throws Exception {
    mvc.perform(multipart(route).header("Idempotency-Key","key")).andExpect(status().isBadRequest());
  }
  @Test void invalidUuid400() throws Exception {
    mvc.perform(get("/api/v1/projects/notuuid/executions/exec/evidences")).andExpect(status().isBadRequest());
  }
  @Test void safe500DoesNotReflectSqlSecretOrInput() throws Exception {
    when(facade.get(project,"exec",id)).thenThrow(new IllegalStateException("SELECT secret FROM sensitive /private/path"));
    mvc.perform(get(route+"/"+id)).andExpect(status().isInternalServerError())
        .andExpect(header().exists("X-Correlation-ID")).andExpect(jsonPath("$.type").value("about:blank"))
        .andExpect(jsonPath("$.title").exists()).andExpect(jsonPath("$.status").value(500))
        .andExpect(jsonPath("$.detail").value("Evidence custody operation failed."))
        .andExpect(jsonPath("$.instance").exists()).andExpect(jsonPath("$.trace").doesNotExist());
  }
  @Test void ancestry404() throws Exception {
    when(facade.get(project,"exec",id)).thenThrow(new EvidenceFailure(404));
    mvc.perform(get(route+"/"+id)).andExpect(status().isNotFound());
  }
  @Test void downloadHasExactBytesAndSafeHeaders() throws Exception {
    byte[] bytes={1,2,3}; when(facade.download(project,"exec",id)).thenReturn(new EvidenceView.Content(id,bytes));
    mvc.perform(get(route+"/"+id+"/content")).andExpect(status().isOk()).andExpect(content().bytes(bytes))
        .andExpect(content().contentType("image/png")).andExpect(header().string("X-Content-Type-Options","nosniff"))
        .andExpect(header().string("Content-Disposition","attachment; filename=\""+id+".png\""));
  }
  @Test void defaultPageAndFilter() throws Exception {
    when(facade.list(project,"exec","case",0,20)).thenReturn(new EvidenceView.Listing(List.of(evidence),0,20,1,1));
    mvc.perform(get(route).param("caseId","case")).andExpect(status().isOk()).andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(20)).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].id").value(id.toString()));
  }
  @Test void errorStatusesMatchContract() throws Exception {
    for(int status:new int[]{400,409,413,415,422}) {
      doThrow(new EvidenceFailure(status)).when(facade).receive(any(),any(),any(),any(),any(),any());
      mvc.perform(multipart(route).file(file()).header("Idempotency-Key","key")).andExpect(status().is(status))
          .andExpect(jsonPath("$.status").value(status)).andExpect(header().exists("X-Correlation-ID"));
    }
  }
}
