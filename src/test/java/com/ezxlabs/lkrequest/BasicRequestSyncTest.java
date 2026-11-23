package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Basic sync request test
 *
 * @author Zero.
 * <p> Created on 2026/6/12 15:33 </p>
 */
public class BasicRequestSyncTest {
    // Request the client
    private Client client;
    // Shared sessions
    private Session session;



    @BeforeEach
    void setup(){
        // Load dynamic link library
        NativeSupport.assumeNetwork();
        client = Client.createDefault();
        session = client.newSession();
    }

    @AfterEach
    void teardown(){
        // Release resources
        if (Objects.nonNull(session)) {
            session.close();
        }
        if (Objects.nonNull(client)) {
            client.close();
        }
    }


    @Test
    void httpGetRequest(){
        // Send a GET request
        Request request = session.get("https://httpbingo.org/get")
                .header("user-agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36");
        try (Response response = request.send()){
            assertEquals(200, response.status());
            assertFalse(response.headers().isEmpty());
        }
    }

}
