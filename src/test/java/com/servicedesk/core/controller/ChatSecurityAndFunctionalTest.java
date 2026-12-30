package com.servicedesk.core.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.servicedesk.core.domain.entity.Ticket;
import com.servicedesk.core.domain.entity.User;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.domain.enums.TicketPriority;
import com.servicedesk.core.domain.enums.TicketStatus;
import com.servicedesk.core.dto.AuthDtos.LoginRequest;
import com.servicedesk.core.dto.ChatDtos.SendChatMessageRequest;
import com.servicedesk.core.dto.TicketDtos.AssignTechnicianRequest;
import com.servicedesk.core.dto.TicketDtos.CreateTicketRequest;
import com.servicedesk.core.dto.TicketDtos.UpdateTicketStatusRequest;
import com.servicedesk.core.repository.TicketRepository;
import com.servicedesk.core.repository.UserRepository;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.security.JwtService;
import com.servicedesk.core.security.StompSecurityInterceptor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ChatSecurityAndFunctionalTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private StompSecurityInterceptor stompInterceptor;

    private final MessageChannel dummyChannel = (message, timeout) -> true;

    private String loginAndGetBearer(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return "Bearer " + json.get("accessToken").asText();
    }

    private User createSecondTechnician() {
        User tech2 = new User();
        tech2.setName("Ricardo Mendes (N2)");
        tech2.setEmail("ricardo.tech@servicedesk.local");
        tech2.setDepartment("Operações de TI");
        tech2.setPasswordHash(passwordEncoder.encode("ServiceDesk@2026"));
        tech2.setRole(Role.TECNICO);
        tech2.setActive(true);
        tech2.setCreatedAt(LocalDateTime.now());
        tech2.setUpdatedAt(LocalDateTime.now());
        return userRepository.save(tech2);
    }

    private Message<byte[]> stompFrame(StompCommand command, String destination, CustomUserDetails user, String authHeader) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setSessionId("sess-" + (user != null ? user.getId() : "anon"));
        if (destination != null) {
            accessor.setDestination(destination);
        }
        if (authHeader != null) {
            accessor.addNativeHeader(HttpHeaders.AUTHORIZATION, authHeader);
        }
        if (user != null) {
            accessor.setUser(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    @DisplayName("STOMP CONNECT: deve rejeitar conexão sem JWT ou com token inválido")
    void stompConnectShouldRequireValidJwt() {
        Message<byte[]> noAuth = stompFrame(StompCommand.CONNECT, null, null, null);
        assertThatThrownBy(() -> stompInterceptor.preSend(noAuth, dummyChannel))
                .isInstanceOf(AccessDeniedException.class);

        Message<byte[]> badAuth = stompFrame(StompCommand.CONNECT, null, null, "Bearer token.invalido.jwt");
        assertThatThrownBy(() -> stompInterceptor.preSend(badAuth, dummyChannel))
                .isInstanceOf(AccessDeniedException.class);

        User admin = userRepository.findByEmailIgnoreCase("admin@servicedesk.local").orElseThrow();
        String validJwt = jwtService.generateToken(new CustomUserDetails(admin));
        Message<byte[]> okAuth = stompFrame(StompCommand.CONNECT, null, null, "Bearer " + validJwt);
        assertThat(stompInterceptor.preSend(okAuth, dummyChannel)).isNotNull();
    }

    @Test
    @DisplayName("RBAC Assigned-Only: técnico NÃO atribuído é bloqueado em REST, STOMP SUBSCRIBE e SEND")
    void unassignedTechnicianMustBeBlockedInRestAndStomp() throws Exception {
        User tech2 = createSecondTechnician();
        CustomUserDetails tech2Details = new CustomUserDetails(tech2);
        String tech2Bearer = loginAndGetBearer(tech2.getEmail(), "ServiceDesk@2026");

        // CHM-2026-0001 está atribuído a tecnico@servicedesk.local (Carlos), NÃO a Ricardo
        Ticket ticket = ticketRepository.findByCodeWithDetails("CHM-2026-0001").orElseThrow();
        long ticketId = ticket.getId();

        // 1. REST GET /messages -> 403 Forbidden
        mockMvc.perform(get("/api/tickets/" + ticketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, tech2Bearer))
                .andExpect(status().isForbidden());

        // 2. REST POST /messages -> 403 Forbidden
        mockMvc.perform(post("/api/tickets/" + ticketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, tech2Bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendChatMessageRequest("Tentativa indevida", false))))
                .andExpect(status().isForbidden());

        // 3. STOMP SUBSCRIBE público -> bloqueado
        Message<byte[]> subPublic = stompFrame(StompCommand.SUBSCRIBE, "/topic/tickets/" + ticketId + "/chat", tech2Details, null);
        assertThatThrownBy(() -> stompInterceptor.preSend(subPublic, dummyChannel))
                .isInstanceOf(RuntimeException.class);

        // 4. STOMP SUBSCRIBE interno -> bloqueado
        Message<byte[]> subInternal = stompFrame(StompCommand.SUBSCRIBE, "/topic/tickets/" + ticketId + "/chat/internal", tech2Details, null);
        assertThatThrownBy(() -> stompInterceptor.preSend(subInternal, dummyChannel))
                .isInstanceOf(RuntimeException.class);

        // 5. STOMP SEND -> bloqueado
        Message<byte[]> sendMsg = stompFrame(StompCommand.SEND, "/app/tickets/" + ticketId + "/chat.send", tech2Details, null);
        assertThatThrownBy(() -> stompInterceptor.preSend(sendMsg, dummyChannel))
                .isInstanceOf(RuntimeException.class);

        // 6. STOMP typing -> bloqueado
        Message<byte[]> sendTyping = stompFrame(StompCommand.SEND, "/app/tickets/" + ticketId + "/chat.typing", tech2Details, null);
        assertThatThrownBy(() -> stompInterceptor.preSend(sendTyping, dummyChannel))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("Reatribuição: técnico anterior perde acesso e novo técnico ganha acesso ao chat")
    void reassignmentShouldRevokePreviousTechAndGrantNewTech() throws Exception {
        User tech1 = userRepository.findByEmailIgnoreCase("tecnico@servicedesk.local").orElseThrow();
        User tech2 = createSecondTechnician();
        CustomUserDetails tech1Details = new CustomUserDetails(tech1);
        CustomUserDetails tech2Details = new CustomUserDetails(tech2);

        String adminBearer = loginAndGetBearer("admin@servicedesk.local", "ServiceDesk@2026");
        String tech1Bearer = loginAndGetBearer(tech1.getEmail(), "ServiceDesk@2026");
        String tech2Bearer = loginAndGetBearer(tech2.getEmail(), "ServiceDesk@2026");

        Ticket ticket = ticketRepository.findByCodeWithDetails("CHM-2026-0001").orElseThrow();
        long ticketId = ticket.getId();

        // Antes da reatribuição: Carlos acessa, Ricardo é bloqueado
        mockMvc.perform(get("/api/tickets/" + ticketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, tech1Bearer))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/tickets/" + ticketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, tech2Bearer))
                .andExpect(status().isForbidden());

        // Admin reatribui o chamado para Ricardo (tech2)
        mockMvc.perform(patch("/api/tickets/" + ticketId + "/assign")
                        .header(HttpHeaders.AUTHORIZATION, adminBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignTechnicianRequest(tech2.getId(), "Escalonamento para especialista"))))
                .andExpect(status().isOk());

        // Após a reatribuição: Carlos perde acesso (REST e STOMP) e Ricardo ganha acesso (REST e STOMP)
        mockMvc.perform(get("/api/tickets/" + ticketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, tech1Bearer))
                .andExpect(status().isForbidden());

        Message<byte[]> oldTechSend = stompFrame(StompCommand.SEND, "/app/tickets/" + ticketId + "/chat.send", tech1Details, null);
        assertThatThrownBy(() -> stompInterceptor.preSend(oldTechSend, dummyChannel))
                .isInstanceOf(RuntimeException.class);

        mockMvc.perform(get("/api/tickets/" + ticketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, tech2Bearer))
                .andExpect(status().isOk());

        Message<byte[]> newTechSub = stompFrame(StompCommand.SUBSCRIBE, "/topic/tickets/" + ticketId + "/chat", tech2Details, null);
        assertThat(stompInterceptor.preSend(newTechSub, dummyChannel)).isNotNull();

        // Valida filtro de saída: frame destinado ao técnico anterior é descartado (null)
        Message<byte[]> outboundToOld = stompFrame(StompCommand.MESSAGE, "/topic/tickets/" + ticketId + "/chat", tech1Details, null);
        assertThat(stompInterceptor.outboundAuthorizationInterceptor().preSend(outboundToOld, dummyChannel)).isNull();
    }

    @Test
    @DisplayName("Notas internas: SOLICITANTE nunca recebe nem envia internalNote=true no chat REST ou STOMP")
    void internalNotesMustBeIsolatedFromRequester() throws Exception {
        User ana = userRepository.findByEmailIgnoreCase("ana.souza@servicedesk.local").orElseThrow();
        CustomUserDetails anaDetails = new CustomUserDetails(ana);
        String anaBearer = loginAndGetBearer(ana.getEmail(), "ServiceDesk@2026");
        String techBearer = loginAndGetBearer("tecnico@servicedesk.local", "ServiceDesk@2026");

        Ticket ticket = ticketRepository.findByCodeWithDetails("CHM-2026-0001").orElseThrow();
        long ticketId = ticket.getId();

        // 1. STOMP SUBSCRIBE no canal interno -> bloqueado para SOLICITANTE
        Message<byte[]> subInternal = stompFrame(StompCommand.SUBSCRIBE, "/topic/tickets/" + ticketId + "/chat/internal", anaDetails, null);
        assertThatThrownBy(() -> stompInterceptor.preSend(subInternal, dummyChannel))
                .isInstanceOf(RuntimeException.class);

        // 2. Técnico envia nota interna pelo chat REST
        MvcResult internalRes = mockMvc.perform(post("/api/tickets/" + ticketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, techBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendChatMessageRequest("Diagnóstico confidencial N2", true))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.internalNote").value(true))
                .andReturn();
        long internalMsgId = objectMapper.readTree(internalRes.getResponse().getContentAsString()).get("id").asLong();

        // 3. Solicitante tenta enviar nota interna -> 403 Forbidden
        mockMvc.perform(post("/api/tickets/" + ticketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendChatMessageRequest("Tentando nota interna", true))))
                .andExpect(status().isForbidden());

        // 4. Solicitante tenta registrar recibo de leitura na nota interna -> 403 Forbidden
        mockMvc.perform(post("/api/tickets/" + ticketId + "/messages/" + internalMsgId + "/read")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer))
                .andExpect(status().isForbidden());

        // 5. Histórico REST para SOLICITANTE contém ZERO mensagens internas
        MvcResult anaHistory = mockMvc.perform(get("/api/tickets/" + ticketId + "/messages?page=0&size=20")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode anaMessages = objectMapper.readTree(anaHistory.getResponse().getContentAsString()).get("messages");
        for (JsonNode msg : anaMessages) {
            assertThat(msg.get("internalNote").asBoolean()).isFalse();
        }
    }

    @Test
    @DisplayName("Persistência, paginação, recibo de leitura e bloqueio em chamado CANCELADO")
    void historyPersistenceReadReceiptsAndCancelledTicketPolicy() throws Exception {
        String anaBearer = loginAndGetBearer("ana.souza@servicedesk.local", "ServiceDesk@2026");

        // Busca categoria ativa
        MvcResult catRes = mockMvc.perform(get("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer))
                .andExpect(status().isOk())
                .andReturn();
        long categoryId = objectMapper.readTree(catRes.getResponse().getContentAsString()).get(0).get("id").asLong();

        // Abre chamado novo (sem técnico atribuído ainda)
        MvcResult created = mockMvc.perform(post("/api/tickets")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTicketRequest(
                                "Teste de histórico do chat",
                                "Chamado criado para validar persistência, paginação e recibo de leitura.",
                                categoryId,
                                null,
                                TicketPriority.MEDIA,
                                null
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long newTicketId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        // Solicitante envia 2 mensagens públicas mesmo sem técnico atribuído
        MvcResult m1 = mockMvc.perform(post("/api/tickets/" + newTicketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendChatMessageRequest("Primeira mensagem", false))))
                .andExpect(status().isCreated())
                .andReturn();
        long m1Id = objectMapper.readTree(m1.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/tickets/" + newTicketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendChatMessageRequest("Segunda mensagem", false))))
                .andExpect(status().isCreated());

        // Histórico paginado (size=1 -> totalElements=2, hasNext=true)
        mockMvc.perform(get("/api/tickets/" + newTicketId + "/messages?page=0&size=1")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasAssignedTechnician").value(false))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.messages[0].content").value("Primeira mensagem"));

        // Registra recibo de leitura
        mockMvc.perform(post("/api/tickets/" + newTicketId + "/messages/" + m1Id + "/read")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastReadMessageId").value(m1Id));

        // Cancela o chamado e confirma bloqueio de envio no chat
        mockMvc.perform(patch("/api/tickets/" + newTicketId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTicketStatusRequest(TicketStatus.CANCELADO, null, "Duplicado"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/tickets/" + newTicketId + "/messages")
                        .header(HttpHeaders.AUTHORIZATION, anaBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendChatMessageRequest("Após cancelamento", false))))
                .andExpect(status().isUnprocessableEntity());
    }
}
