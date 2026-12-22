/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.Region;
import org.eclipse.jface.text.contentassist.CompletionProposal;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.jface.text.quickassist.IQuickAssistInvocationContext;
import org.eclipse.jface.text.quickassist.IQuickAssistProcessor;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.ISourceViewer;
import org.eclipse.jface.text.source.TextInvocationContext;
import org.eclipse.osgi.util.NLS;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.markers.IssueSamples;

/** Tests what the hover and the quick fixes of the editor offer for an issue. */
public class EditorIssueTest
{
    private static final String TEXT = "Запрос.Выполнить();\nБ = 2;\n";

    private final IFile file = ResourcesPlugin.getWorkspace().getRoot().getProject("editor-issue-test")
        .getFile("a.bsl");

    private final FakeEditor editor = new FakeEditor(file, TEXT);

    private final MergedIssue minor = IssueSamples.live("minor", 1, TEXT);

    private final MergedIssue blocker =
        IssueSamples.issue("blocker", SonarSeverity.BLOCKER, IssuePlace.REPORTED, 1, null, null);

    @Test
    public void theHoverShowsTheMostSevereIssueFirstAndTheProblemsOfOthers()
    {
        add(new SonarAnnotation(file, minor), 0, 18);
        add(new SonarAnnotation(file, blocker), 7, 9);
        add(new Annotation("edt", false, "error of EDT"), 7, 3);
        add(new Annotation("folding", false, "no problem"), 0, 20);

        HoverContent content = HoverContent.at(editor.model, 8, annotation -> "edt".equals(annotation.getType()));

        assertEquals(List.of("blocker", "minor"), content.issues().stream().map(EditorIssue::key).toList());
        assertEquals(List.of("error of EDT"), content.others());
        assertEquals(new Region(7, 9), content.region());
        assertEquals(NLS.bind(Messages.IssueHover_Details, Messages.IssueHover_Blocker,
            Messages.IssueHover_OriginServer), HoverContent.details(content.issues().get(0)));
        assertEquals(NLS.bind(Messages.IssueHover_Details, Messages.IssueHover_Major,
            Messages.IssueHover_OriginLive), HoverContent.details(content.issues().get(1)));
    }

    @Test
    public void withoutAnIssueTheHoverIsLeftToOthers()
    {
        add(new SonarAnnotation(file, minor), 0, 6);
        add(new Annotation("edt", false, "error of EDT"), 7, 3);

        assertNull(HoverContent.at(editor.model, 8, annotation -> true));
    }

    @Test
    public void quickFixesFollowThoseOfTheEditor()
    {
        add(new SonarAnnotation(file, minor), 0, 6);
        ICompletionProposal other = new CompletionProposal("x", 0, 0, 0);
        SonarQuickAssistProcessor processor = new SonarQuickAssistProcessor(original(other));

        // The caret is in the line, but not in the underlined text.
        assertArrayEquals(new String[] { other.getDisplayString(), NLS.bind(Messages.IssueAction_Suppress, "Rule"),
            NLS.bind(Messages.IssueAction_DescribeRule, "Rule"), Messages.IssueAction_ShowInList },
            labels(processor.computeQuickAssistProposals(contextAt(12))));
        assertArrayEquals("another line", new String[] { other.getDisplayString() },
            labels(processor.computeQuickAssistProposals(contextAt(TEXT.length() - 2))));
        assertTrue(processor.canFix(new SonarAnnotation(file, minor)));
    }

    @Test
    public void anIssueWithoutAVerifiedLineCannotBeSuppressed()
    {
        add(new SonarAnnotation(file, blocker), 0, 6);

        assertArrayEquals(new String[] { NLS.bind(Messages.IssueAction_DescribeRule, "Rule"),
            Messages.IssueAction_ShowInList },
            labels(new SonarQuickAssistProcessor(null).computeQuickAssistProposals(contextAt(0))));
    }

    @Test
    public void rulePageIsOnTheServerOrInTheDocumentationOfTheEngine()
    {
        assertEquals("https://sonar.example.org/coding_rules?open=bsl%3ATypo&rule_key=bsl%3ATypo",
            IssueActions.rulePage(Optional.of("https://sonar.example.org"), "bsl:Typo"));
        assertEquals("https://1c-syntax.github.io/bsl-language-server/diagnostics/Typo",
            IssueActions.rulePage(Optional.empty(), "bsl:Typo"));
        assertEquals("https://1c-syntax.github.io/bsl-language-server/diagnostics/Typo",
            IssueActions.rulePage(Optional.of("https://sonar.example.org"), "Typo"));
    }

    private void add(Annotation annotation, int offset, int length)
    {
        editor.model.addAnnotation(annotation, new Position(offset, length));
    }

    private IQuickAssistInvocationContext contextAt(int offset)
    {
        ISourceViewer viewer = (ISourceViewer)Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] { ISourceViewer.class }, (proxy, method, arguments) -> switch (method.getName())
            {
                case "getAnnotationModel" -> editor.model;
                case "getDocument" -> editor.document;
                default -> null;
            });
        return new TextInvocationContext(viewer, offset, 0);
    }

    private static IQuickAssistProcessor original(ICompletionProposal proposal)
    {
        return new IQuickAssistProcessor()
        {
            @Override
            public String getErrorMessage()
            {
                return null;
            }

            @Override
            public boolean canFix(Annotation annotation)
            {
                return false;
            }

            @Override
            public boolean canAssist(IQuickAssistInvocationContext context)
            {
                return false;
            }

            @Override
            public ICompletionProposal[] computeQuickAssistProposals(IQuickAssistInvocationContext context)
            {
                return new ICompletionProposal[] { proposal };
            }
        };
    }

    private static String[] labels(ICompletionProposal[] proposals)
    {
        return Stream.of(proposals).map(ICompletionProposal::getDisplayString).toArray(String[]::new);
    }
}
