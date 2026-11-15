package com.teampulse.habit.security;

import java.util.Collection;
import java.util.UUID;

public interface IdentityAuthorizationClient {

    IdentityAuthorizationResult authorize(UUID teamId, UUID viewerEmployeeId,
                                          Collection<UUID> ownerEmployeeIds);
}