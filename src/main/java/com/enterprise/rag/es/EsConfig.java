package com.enterprise.rag.es;

import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;

/**
 * ES 客户端装配(直连原生 client,混合检索需要引擎原生能力)。
 */
@Configuration
public class EsConfig {

    @Bean(destroyMethod = "close")
    public RestClient restClient(@Value("${app.es.uris}") String uris) {
        return RestClient.builder(HttpHost.create(uris)).build();
    }

    @Bean(destroyMethod = "close")
    public ElasticsearchClient elasticsearchClient(RestClient restClient) {
        return new ElasticsearchClient(new RestClientTransport(restClient, new JacksonJsonpMapper()));
    }
}
