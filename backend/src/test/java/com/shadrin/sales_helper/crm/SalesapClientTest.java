package com.shadrin.sales_helper.crm;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SalesapClientTest {

    private static final String JSON = """
            {"data":{"id":"7975159","type":"companies","attributes":{"name":"УВМ-Сталь","general-phone":"+73432883030","city":"Екатеринбург","inn":""},
              "relationships":{"responsible":{"data":{"id":"1","type":"users"}},
                "contacts":{"data":[{"id":"2","type":"contacts"}]},
                "deals":{"data":[{"id":"3","type":"deals"}]},
                "status":{"data":null}}},
             "included":[
               {"id":"1","type":"users","attributes":{"first-name":"Александр","last-name":""}},
               {"id":"2","type":"contacts","attributes":{"last-name":"Екатерина","first-name":"","position":"закупки","email":"e@uvm.ru"}},
               {"id":"3","type":"deals","attributes":{"name":"Квалификация","amount":"0.0"},"relationships":{"stage":{"data":null}}}]}
            """;

    @Test
    void parsesCompanyContactsAndDeals() throws Exception {
        ClientContext ctx = SalesapClient.parseContext(new ObjectMapper().readTree(JSON));

        assertThat(ctx.companyId()).isEqualTo("7975159");
        assertThat(ctx.name()).isEqualTo("УВМ-Сталь");
        assertThat(ctx.city()).isEqualTo("Екатеринбург");
        assertThat(ctx.responsible()).isEqualTo("Александр");
        assertThat(ctx.contacts()).extracting(ClientContext.Contact::name).containsExactly("Екатерина");
        assertThat(ctx.deals()).extracting(ClientContext.Deal::name).containsExactly("Квалификация");
    }

    @Test
    void promptTextSkipsEmptyFieldsAndZeroAmount() throws Exception {
        ClientContext ctx = SalesapClient.parseContext(new ObjectMapper().readTree(JSON));
        String text = ctx.promptText();

        assertThat(text).contains("Компания: УВМ-Сталь").contains("Екатерина (закупки)").contains("Квалификация");
        assertThat(text).doesNotContain("ИНН").doesNotContain("0.0");
    }
}
