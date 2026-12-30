package com.jongsoft.finance.core.domain.service.vector;

import com.jongsoft.finance.configuration.VectorConfiguration;
import com.jongsoft.finance.core.domain.service.Encryption;
import com.jongsoft.lang.Control;

import dev.langchain4j.model.embedding.EmbeddingModel;

import io.micronaut.context.annotation.Factory;
import io.micronaut.core.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import javax.sql.DataSource;

@Factory
public class EmbeddingStoreFactory {

    private final VectorConfiguration vectorConfiguration;
    private final EmbeddingModel embeddingModel;
    private final DataSource dataSource;
    private final Encryption encryption;

    public EmbeddingStoreFactory(
            VectorConfiguration vectorConfiguration,
            EmbeddingModel embeddingModel,
            @Nullable DataSource dataSource) {
        this.vectorConfiguration = vectorConfiguration;
        this.embeddingModel = embeddingModel;
        this.dataSource = dataSource;
        this.encryption = new Encryption();
    }

    public PledgerVectorStore createEmbeddingStore(String purpose) {
        if (vectorConfiguration.getStorageType() == VectorConfiguration.StorageType.PGSQL) {
            return new ContextAwarePgSQLStore(purpose, dataSource);
        }

        // Even models with the same dimension can use incompatible vector spaces.
        // Model names may contain path separators, so use a stable directory identifier.
        var model = embeddingModel.getClass().getName() + ":" + embeddingModel.modelName() + ":"
                + embeddingModel.dimension();
        var storagePath = Path.of(vectorConfiguration.getStorage())
                .resolve(UUID.nameUUIDFromBytes(model.getBytes(StandardCharsets.UTF_8))
                        .toString());
        if (!Files.exists(storagePath)) {
            Control.Try(() -> Files.createDirectories(storagePath));
        }

        return new ContextAwareInMemoryStore(
                storagePath.resolve(purpose + ".store"),
                encryption,
                vectorConfiguration.getPassKey());
    }
}
