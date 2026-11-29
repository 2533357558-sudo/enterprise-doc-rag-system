package com.enterprise.rag.tenant;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.GetResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;

/**
 * 共享空间(空间码改造):访客 ID 永不改变,「绑定空间码」只建立一层加入关系,解绑即恢复私库。
 *
 * 数据模型:rag-spaces 索引,一条记录 = 一个访客的加入关系(_id = tenantId,字段 spaceCode/joinedAt)。
 * 可见范围规则(只展开一层,避免空间之间传递泄漏):
 *   scope(T) = {T} ∪ participants(space)
 *   其中 space = T 加入的空间码(未加入则为 T 自己的空间码),
 *        participants(S) = 创建者(S 本身)+ 所有绑定 S 的访客。
 * 上传永远记在自己名下 → 解绑后自己上传的文档保留、他人的文档消失,天然满足需求。
 */
@Service
public class SpaceService {

    public static final String SPACES_INDEX = "rag-spaces";
    public static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private final ElasticsearchClient client;

    public SpaceService(ElasticsearchClient client) {
        this.client = client;
    }

    /** 幂等创建 rag-spaces 索引。 */
    public void ensureIndex() throws IOException {
        if (!client.indices().exists(e -> e.index(SPACES_INDEX)).value()) {
            client.indices().create(c -> c.index(SPACES_INDEX).mappings(m -> m
                    .properties("tenantId", p -> p.keyword(k -> k))
                    .properties("spaceCode", p -> p.keyword(k -> k))
                    .properties("joinedAt", p -> p.date(d -> d))));
        }
    }

    /** 加入空间(绑定)。空间码与自身 ID 相同视为解绑(自己的空间无需加入)。 */
    public void join(String spaceCode, String tenantId) throws IOException {
        if (spaceCode == null || !CODE_PATTERN.matcher(spaceCode).matches()) {
            throw new IllegalArgumentException("空间码格式不正确(8-64 位字母数字)");
        }
        if (spaceCode.equals(tenantId)) {
            leave(tenantId);
            return;
        }
        client.index(i -> i.index(SPACES_INDEX).id(tenantId)
                .document(Map.of("tenantId", tenantId, "spaceCode", spaceCode,
                        "joinedAt", Instant.now().toString()))
                .refresh(Refresh.True));
    }

    /** 退出已加入的空间(解绑;未加入时幂等)。 */
    public void leave(String tenantId) throws IOException {
        client.delete(d -> d.index(SPACES_INDEX).id(tenantId).refresh(Refresh.True));
    }

    /** 当前加入的空间码,未加入返回 null。 */
    public String joinedSpace(String tenantId) throws IOException {
        GetResponse<Map> resp = client.get(g -> g.index(SPACES_INDEX).id(tenantId), Map.class);
        if (!resp.found() || resp.source() == null || resp.source().get("spaceCode") == null) {
            return null;
        }
        return String.valueOf(resp.source().get("spaceCode"));
    }

    /** 空间参与者 = 创建者(空间码本身)+ 所有绑定该码的访客。 */
    public List<String> participants(String spaceCode) throws IOException {
        SearchResponse<Map> resp = client.search(s -> s.index(SPACES_INDEX).size(100)
                .query(q -> q.term(t -> t.field("spaceCode").value(spaceCode))), Map.class);
        List<String> list = new ArrayList<>();
        list.add(spaceCode);
        for (Hit<Map> h : resp.hits().hits()) {
            if (h.source() != null && h.source().get("tenantId") != null
                    && !spaceCode.equals(String.valueOf(h.source().get("tenantId")))) {
                list.add(String.valueOf(h.source().get("tenantId")));
            }
        }
        return list;
    }

    /** 检索/列表/阅读的可见范围;tenantId 为 null(评测路径)返回 null 表示不限定。 */
    public List<String> scope(String tenantId) throws IOException {
        if (tenantId == null) {
            return null;
        }
        String joined = joinedSpace(tenantId);
        String space = joined != null ? joined : tenantId;
        List<String> scope = new ArrayList<>(participants(space));
        if (!scope.contains(tenantId)) {
            scope.add(tenantId);
        }
        return scope;
    }

    /** 空间信息(前端展示):自己的空间码、加入的空间码、空间人数。 */
    public Map<String, Object> info(String tenantId) throws IOException {
        String joined = joinedSpace(tenantId);
        int memberCount = joined == null ? 0 : participants(joined).size();
        return Map.of("myCode", tenantId,
                "joinedCode", joined == null ? "" : joined,
                "memberCount", memberCount);
    }
}
