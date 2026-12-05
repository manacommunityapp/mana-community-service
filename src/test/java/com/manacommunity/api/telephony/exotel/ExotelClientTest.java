package com.manacommunity.api.telephony.exotel;

import com.manacommunity.api.telephony.exotel.service.ExotelClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ExotelClientTest {

    private static final String URL = "https://api.exotel.test/v1/Accounts/acme/Calls/connect.json";

    private static ExotelClient configured(RestClient.Builder builder) {
        ExotelClient client = new ExotelClient(builder);
        ReflectionTestUtils.setField(client, "enabled", true);
        ReflectionTestUtils.setField(client, "accountSid", "acme");
        ReflectionTestUtils.setField(client, "apiKey", "k");
        ReflectionTestUtils.setField(client, "apiToken", "t");
        ReflectionTestUtils.setField(client, "baseUrl", "https://api.exotel.test");
        ReflectionTestUtils.setField(client, "callerId", "+918040000000");
        ReflectionTestUtils.setField(client, "ivrFlowUrl", "http://my.exotel.test/flow");
        return client;
    }

    @Test
    @DisplayName("a call is placed only when Exotel returns a SID")
    void placesCall() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"Call\":{\"Sid\":\"abc\",\"Status\":\"in-progress\"}}",
                        MediaType.APPLICATION_JSON));

        ExotelClient.CallResult result = configured(builder).ivrCall("+919000000001", "ref");

        assertThat(result.placed()).isTrue();
        assertThat(result.callSid()).isEqualTo("abc");
        server.verify();
    }

    @Test
    @DisplayName("a provider error is reported as failed")
    void reportsFailure() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer.bindTo(builder).build().expect(requestTo(URL)).andRespond(withServerError());

        ExotelClient.CallResult result = configured(builder).bridge("+911", "+912", null, null);

        assertThat(result.placed()).isFalse();
        assertThat(result.status()).isEqualTo(ExotelClient.FAILED);
    }

    @Test
    @DisplayName("without credentials nothing is sent and the result says so")
    void notConfigured() {
        ExotelClient.CallResult result = new ExotelClient(RestClient.builder()).ivrCall("+919000000001", "ref");

        assertThat(result.placed()).isFalse();
        assertThat(result.status()).isEqualTo(ExotelClient.NOT_CONFIGURED);
        assertThat(result.callSid()).isNull();
    }
}
