package com.servicedesk.core.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.servicedesk.core.domain.enums.TicketPriority;
import com.servicedesk.core.domain.enums.TicketStatus;
import com.servicedesk.core.dto.AuthDtos.LoginRequest;
import com.servicedesk.core.dto.TicketDtos.CreateCommentRequest;
import com.servicedesk.core.dto.TicketDtos.CreateTicketRequest;
import com.servicedesk.core.dto.TicketDtos.UpdateTicketPriorityRequest;
import com.servicedesk.core.dto.TicketDtos.UpdateTicketStatusRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SecurityAndRbacIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String loginAndGetBearer(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return "Bearer " + json.get("accessToken").asText();
    }

    @Test
    @DisplayName("RBAC: Solicitante não pode visualizar nem fechar chamado de outro usuário e não pode editar prioridade")
    void requesterCannotAccessOthersTicketOrEditPriority() throws Exception {
        String anaToken = loginAndGetBearer("ana.souza@servicedesk.local", "ServiceDesk@2026");
        String brunoToken = loginAndGetBearer("bruno.lima@servicedesk.local", "ServiceDesk@2026");

        // Ana lista seus próprios chamados do seed (CHM-2026-0001 e CHM-2026-0002)
        MvcResult anaList = mockMvc.perform(get("/api/tickets")
                        .header(HttpHeaders.AUTHORIZATION, anaToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode anaTickets = objectMapper.readTree(anaList.getResponse().getContentAsString());
        assertThat(anaTickets.size()).isGreaterThanOrEqualTo(2);

        long anaResolvedTicketId = -1L;
        long anaInProgressTicketId = -1L;
        for (JsonNode node : anaTickets) {
            if ("RESOLVIDO".equals(node.get("status").asText())) {
                anaResolvedTicketId = node.get("id").asLong();
            }
            if ("EM_ATENDIMENTO".equals(node.get("status").asText())) {
                anaInProgressTicketId = node.get("id").asLong();
            }
        }
        assertThat(anaResolvedTicketId).isPositive();
        assertThat(anaInProgressTicketId).isPositive();

        // 1. Bruno tenta acessar detalhes do chamado de Ana -> 403 Forbidden
        mockMvc.perform(get("/api/tickets/" + anaInProgressTicketId)
                        .header(HttpHeaders.AUTHORIZATION, brunoToken))
                .andExpect(status().isForbidden());

        // 2. Bruno tenta fechar o chamado RESOLVIDO de Ana -> 403 Forbidden
        mockMvc.perform(patch("/api/tickets/" + anaResolvedTicketId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, brunoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateTicketStatusRequest(TicketStatus.FECHADO, null, "Tentativa indevida")
                        )))
                .andExpect(status().isForbidden());

        // 3. A própria Ana tenta editar a prioridade do seu chamado -> 403 Forbidden
        mockMvc.perform(patch("/api/tickets/" + anaInProgressTicketId + "/priority")
                        .header(HttpHeaders.AUTHORIZATION, anaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateTicketPriorityRequest(TicketPriority.CRITICA, "Quero prioridade crítica")
                        )))
                .andExpect(status().isForbidden());

        // 4. Solicitante tenta acessar endpoints exclusivos de ADMIN (/api/users e /api/kpis/summary) -> 403 Forbidden
        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, anaToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/kpis/summary").header(HttpHeaders.AUTHORIZATION, anaToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Notas Internas: Invisíveis para SOLICITANTE, bloqueadas na criação por SOLICITANTE e visíveis para TECNICO")
    void internalCommentsShouldBeHiddenAndForbiddenForRequester() throws Exception {
        String anaToken = loginAndGetBearer("ana.souza@servicedesk.local", "ServiceDesk@2026");
        String techToken = loginAndGetBearer("tecnico@servicedesk.local", "ServiceDesk@2026");

        // Localiza CHM-2026-0001 de Ana (que já possui 1 comentário público e 1 nota interna no seed)
        MvcResult listRes = mockMvc.perform(get("/api/tickets")
                        .header(HttpHeaders.AUTHORIZATION, anaToken))
                .andExpect(status().isOk())
                .andReturn();
        long ticketId = -1L;
        for (JsonNode t : objectMapper.readTree(listRes.getResponse().getContentAsString())) {
            if ("CHM-2026-0001".equals(t.get("code").asText())) {
                ticketId = t.get("id").asLong();
            }
        }
        assertThat(ticketId).isPositive();

        // Solicitante tenta postar nota interna -> 403 Forbidden
        mockMvc.perform(post("/api/tickets/" + ticketId + "/comments")
                        .header(HttpHeaders.AUTHORIZATION, anaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateCommentRequest("Tentando criar nota interna", true)
                        )))
                .andExpect(status().isForbidden());

        // Solicitante consulta comentários -> vê apenas o público (internalNote = false)
        MvcResult anaCommentsRes = mockMvc.perform(get("/api/tickets/" + ticketId + "/comments")
                        .header(HttpHeaders.AUTHORIZATION, anaToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode anaComments = objectMapper.readTree(anaCommentsRes.getResponse().getContentAsString());
        assertThat(anaComments).hasSize(1);
        assertThat(anaComments.get(0).get("internalNote").asBoolean()).isFalse();

        // Técnico consulta comentários do mesmo chamado -> vê o público E a nota interna (2 comentários)
        MvcResult techCommentsRes = mockMvc.perform(get("/api/tickets/" + ticketId + "/comments")
                        .header(HttpHeaders.AUTHORIZATION, techToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode techComments = objectMapper.readTree(techCommentsRes.getResponse().getContentAsString());
        assertThat(techComments).hasSize(2);
    }

    @Test
    @DisplayName("Fluxo completo E2E: Abertura, Pausa/Retomada de SLA, Resolução, Fechamento, Auditoria e KPIs Admin")
    void fullTicketLifecycleAndAdminKpis() throws Exception {
        String anaToken = loginAndGetBearer("ana.souza@servicedesk.local", "ServiceDesk@2026");
        String techToken = loginAndGetBearer("tecnico@servicedesk.local", "ServiceDesk@2026");
        String adminToken = loginAndGetBearer("admin@servicedesk.local", "ServiceDesk@2026");

        // Busca uma categoria ativa
        MvcResult catRes = mockMvc.perform(get("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, anaToken))
                .andExpect(status().isOk())
                .andReturn();
        long categoryId = objectMapper.readTree(catRes.getResponse().getContentAsString()).get(0).get("id").asLong();

        // 1. Ana abre novo chamado
        MvcResult createdRes = mockMvc.perform(post("/api/tickets")
                        .header(HttpHeaders.AUTHORIZATION, anaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTicketRequest(
                                "Outlook travando ao sincronizar arquivo OST",
                                "O cliente Outlook fecha inesperadamente após carregar caixa compartilhada do Financeiro.",
                                categoryId,
                                null,
                                TicketPriority.MEDIA,
                                null
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ABERTO"))
                .andReturn();

        long ticketId = objectMapper.readTree(createdRes.getResponse().getContentAsString()).get("id").asLong();

        // 2. Técnico inicia atendimento -> assume automaticamente o chamado e registra firstResponseAt
        mockMvc.perform(patch("/api/tickets/" + ticketId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, techToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateTicketStatusRequest(TicketStatus.EM_ATENDIMENTO, null, "Iniciando diagnóstico")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EM_ATENDIMENTO"))
                .andExpect(jsonPath("$.technicianName").isNotEmpty());

        // 3. Técnico pausa SLA aguardando retorno da usuária
        mockMvc.perform(patch("/api/tickets/" + ticketId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, techToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateTicketStatusRequest(TicketStatus.AGUARDANDO_USUARIO, null, "Aguardando print do erro")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AGUARDANDO_USUARIO"))
                .andExpect(jsonPath("$.sla.slaStatus").value("PAUSADO"))
                .andExpect(jsonPath("$.sla.paused").value(true));

        // 4. Solicitante responde via comentário público -> retoma automaticamente para EM_ATENDIMENTO e despausa SLA
        mockMvc.perform(post("/api/tickets/" + ticketId + "/comments")
                        .header(HttpHeaders.AUTHORIZATION, anaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateCommentRequest("Segue retorno: perfil recriado em modo seguro funcionou.", false)
                        )))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/tickets/" + ticketId)
                        .header(HttpHeaders.AUTHORIZATION, anaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EM_ATENDIMENTO"))
                .andExpect(jsonPath("$.sla.paused").value(false));

        // 5. Técnico resolve informando resumo obrigatório da solução
        mockMvc.perform(patch("/api/tickets/" + ticketId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, techToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateTicketStatusRequest(
                                        TicketStatus.RESOLVIDO,
                                        "Arquivo OST reconstruído e cache Exchange limpo na estação.",
                                        null
                                )
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVIDO"))
                .andExpect(jsonPath("$.sla.slaStatus").value("CUMPRIDO"));

        // 6. Solicitante valida e fecha o chamado
        MvcResult closedRes = mockMvc.perform(patch("/api/tickets/" + ticketId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, anaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateTicketStatusRequest(TicketStatus.FECHADO, null, "Atendimento validado")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FECHADO"))
                .andReturn();

        JsonNode closedJson = objectMapper.readTree(closedRes.getResponse().getContentAsString());
        assertThat(closedJson.get("auditLogs").size()).isGreaterThanOrEqualTo(6);

        // 7. Admin consulta resumo gerencial de KPIs
        mockMvc.perform(get("/api/kpis/summary")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTickets").isNumber())
                .andExpect(jsonPath("$.slaResolutionCompliancePercent").isNumber())
                .andExpect(jsonPath("$.mttrHours").isNumber())
                .andExpect(jsonPath("$.volumeByCategory").isArray());
    }
}
