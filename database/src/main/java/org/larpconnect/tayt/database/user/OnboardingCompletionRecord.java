package org.larpconnect.tayt.database.user;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;

/**
 * Immutable result of an onboarding completion or post-onboarding profile replay across {@code
 * tayt_user.*} profile tables and {@code tayt_admin.user_onboarding_completions}.
 *
 * @param profile updated immutable user profile snapshot
 * @param completeTime UTC timestamp when onboarding completion was originally recorded ({@code
 *     tayt_admin.user_onboarding_completions.completed_at})
 */
@Immutable
public record OnboardingCompletionRecord(UserProfileRecord profile, Instant completeTime) {}
