package com.demo.upimesh;

import com.demo.upimesh.model.AccountRepository;
import com.demo.upimesh.model.Transaction;
import com.demo.upimesh.model.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:interview")
@AutoConfigureMockMvc
class InterviewDemoTest {
    @Autowired MockMvc mvc;
    @Autowired AccountRepository accounts;
    @Autowired TransactionRepository ledger;

    @BeforeEach
    void reset() throws Exception {
        mvc.perform(post("/api/mesh/reset")).andExpect(status().isOk());
    }

    private BigDecimal balance(String vpa) {
        return accounts.findById(vpa).orElseThrow().getBalance();
    }

    private void send(String amount, int ttl) throws Exception {
        mvc.perform(post("/api/demo/send").contentType(APPLICATION_JSON).content("""
            {"senderVpa":"alice@demo","receiverVpa":"bob@demo","amount":%s,"ttl":%d}
            """.formatted(amount, ttl))).andExpect(status().isOk()).andExpect(jsonPath("$.packetId").isString());
    }

    @Test
    void dashboardAndTwoBridgeWalkthrough() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string(containsString("UPI")));
        var before = balance("alice@demo");
        var receiver = balance("bob@demo");
        long count = ledger.count();
        send("500", 2);
        mvc.perform(post("/api/mesh/flush")).andExpect(jsonPath("$.uploadsAttempted").value(0));
        mvc.perform(post("/api/mesh/gossip")).andExpect(jsonPath("$.transfers").value(4));
        assertEquals(before, balance("alice@demo"));
        mvc.perform(post("/api/mesh/flush")).andExpect(jsonPath("$.uploadsAttempted").value(2))
                .andExpect(jsonPath("$.results[*].outcome", containsInAnyOrder("SETTLED", "DUPLICATE_DROPPED")));
        mvc.perform(post("/api/mesh/flush")).andExpect(jsonPath("$.results[*].outcome",
                containsInAnyOrder("DUPLICATE_DROPPED", "DUPLICATE_DROPPED")));
        assertEquals(count + 1, ledger.count());
        assertEquals(1, ledger.findTop20ByOrderByIdDesc().get(0).getHopCount());
        assertEquals(before.subtract(new BigDecimal("500")), balance("alice@demo"));
        assertEquals(receiver.add(new BigDecimal("500")), balance("bob@demo"));
    }

    @Test
    void refusedPaymentNeverReportsSettlement() throws Exception {
        var before = balance("alice@demo");
        var receiver = balance("bob@demo");
        send("99999", 5);
        mvc.perform(post("/api/mesh/gossip"));
        mvc.perform(post("/api/mesh/flush")).andExpect(jsonPath("$.results[*].outcome",
                containsInAnyOrder("REJECTED", "DUPLICATE_DROPPED")));
        assertEquals(Transaction.Status.REJECTED, ledger.findTop20ByOrderByIdDesc().get(0).getStatus());
        assertEquals(before, balance("alice@demo"));
        assertEquals(receiver, balance("bob@demo"));
    }

    @Test
    void zeroHopsCannotReachBridge() throws Exception {
        send("1", 0);
        mvc.perform(post("/api/mesh/gossip")).andExpect(jsonPath("$.transfers").value(0));
        mvc.perform(post("/api/mesh/flush")).andExpect(jsonPath("$.uploadsAttempted").value(0));
    }

    @Test
    void invalidAmountDoesNotEnterMesh() throws Exception {
        mvc.perform(post("/api/demo/send").contentType(APPLICATION_JSON).content("""
                {"senderVpa":"alice@demo","receiverVpa":"bob@demo","amount":-1}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/mesh/gossip")).andExpect(jsonPath("$.transfers").value(0));
    }
}
