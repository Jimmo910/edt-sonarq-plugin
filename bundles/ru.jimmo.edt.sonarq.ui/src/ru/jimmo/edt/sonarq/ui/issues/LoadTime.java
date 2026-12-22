/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import ru.jimmo.edt.sonarq.core.state.ProjectIssuesSnapshot;

/** Writes when the list was loaded: only the time for today, with the date for an older list. */
final class LoadTime
{
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm"); //$NON-NLS-1$

    private final Clock clock;

    /**
     * @param clock the current time and the time zone of the user, not {@code null}
     */
    LoadTime(Clock clock)
    {
        this.clock = clock;
    }

    /**
     * @param snapshot the issues, not {@code null}
     * @return when the shown list was loaded, the older time of the two lists; {@code null} when nothing was
     */
    static Instant of(ProjectIssuesSnapshot snapshot)
    {
        Instant baseline = snapshot.baseline().loadedAt();
        Instant mergeRequest = snapshot.mergeRequest().loadedAt();
        if (baseline == null || mergeRequest == null)
        {
            return baseline != null ? baseline : mergeRequest;
        }
        return baseline.isBefore(mergeRequest) ? baseline : mergeRequest;
    }

    /** "at 17:12" or "on December 21 at 17:12". */
    String at(Instant moment)
    {
        return write(moment, IssuesMessages.Time_In_Today, IssuesMessages.Time_In_Date);
    }

    /** "from 17:12" or "from December 21, 17:12". */
    String from(Instant moment)
    {
        return write(moment, IssuesMessages.Time_From_Today, IssuesMessages.Time_From_Date);
    }

    /** "17:12", with the date for an older list. */
    String brief(Instant moment)
    {
        String time = TIME.format(local(moment));
        return isToday(moment) ? time : date(moment) + ", " + time; //$NON-NLS-1$
    }

    private String write(Instant moment, String today, String otherDay)
    {
        String time = TIME.format(local(moment));
        return isToday(moment) ? IssuesMessages.format(today, time)
            : IssuesMessages.format(otherDay, date(moment), time);
    }

    private String date(Instant moment)
    {
        return DateTimeFormatter
            .ofPattern(IssuesMessages.Time_DateFormat, Locale.forLanguageTag(IssuesMessages.Language))
            .format(local(moment));
    }

    private boolean isToday(Instant moment)
    {
        return local(moment).toLocalDate().equals(LocalDate.now(clock));
    }

    private ZonedDateTime local(Instant moment)
    {
        return moment.atZone(clock.getZone());
    }
}
