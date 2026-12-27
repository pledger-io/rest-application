package com.jongsoft.finance.core.domain.service;

import com.jongsoft.finance.StatusException;
import com.jongsoft.finance.configuration.SecuritySettings;
import com.jongsoft.finance.configuration.StorageSettings;
import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.core.adapter.api.UserProvider;
import com.jongsoft.finance.core.domain.AuthenticationFacade;
import com.jongsoft.finance.core.domain.commands.ReplaceFileCommand;
import com.jongsoft.finance.core.domain.model.UserAccount;
import com.jongsoft.finance.core.value.UserIdentifier;
import com.jongsoft.lang.Control;
import com.jongsoft.lang.control.Optional;

import io.micronaut.runtime.event.annotation.EventListener;

import jakarta.inject.Singleton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

@Singleton
class DiskStorageService implements StorageService {

    private final Logger log = LoggerFactory.getLogger(DiskStorageService.class);

    private final SecuritySettings securitySettings;
    private final AuthenticationFacade authenticationFacade;
    private final UserProvider userProvider;
    private final Path uploadRootDirectory;
    private final Encryption encryption;

    public DiskStorageService(
            SecuritySettings securitySettings,
            AuthenticationFacade authenticationFacade,
            UserProvider userProvider,
            StorageSettings storageLocation) {
        this.securitySettings = securitySettings;
        this.authenticationFacade = authenticationFacade;
        this.userProvider = userProvider;
        this.encryption = new Encryption();

        uploadRootDirectory = Path.of(storageLocation.getLocation(), "upload");
        if (Files.notExists(uploadRootDirectory)) {
            Control.Try(() -> Files.createDirectory(uploadRootDirectory));
        }
    }

    @Override
    public String store(byte[] content) {
        var token = UUID.randomUUID().toString();

        byte[] toStore;
        if (securitySettings.isEncrypt()) {
            toStore = encryption.encrypt(content, getEncryptionTokenForUser());
        } else {
            toStore = content;
        }

        try {
            Files.write(
                    uploadRootDirectory.resolve(token),
                    toStore,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.CREATE_NEW);
            return token;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public Optional<byte[]> read(String token) {
        try {
            var readResult = Files.readAllBytes(uploadRootDirectory.resolve(token));

            if (securitySettings.isEncrypt()) {
                readResult = encryption.decrypt(readResult, getEncryptionTokenForUser());
            }

            return Control.Option(readResult);
        } catch (IOException e) {
            return Control.Option();
        } catch (IllegalStateException e) {
            log.warn("Cannot access file with token {}", token, e);
            throw StatusException.notAuthorized("Cannot access file with token " + token);
        }
    }

    @Override
    public Path getUploadPath() {
        return uploadRootDirectory;
    }

    @Override
    public void remove(String token) {
        try {
            Files.deleteIfExists(uploadRootDirectory.resolve(token));
        } catch (IOException e) {
            log.warn("Cannot remove file with token {}", token, e);
            throw new IllegalStateException("Cannot locate content for token " + token);
        }
    }

    @EventListener
    public void onStorageChangeEvent(ReplaceFileCommand event) {
        if (event.oldFileCode() != null) {
            this.remove(event.oldFileCode());
        }
    }

    private String getEncryptionTokenForUser() {
        return userProvider
                .lookup(new UserIdentifier(authenticationFacade.authenticated()))
                .map(UserAccount::getSecret)
                .getOrThrow(
                        () -> StatusException.internalError("Cannot correctly determine user."));
    }
}
