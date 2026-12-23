/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.ILogListener;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.Region;
import org.eclipse.jface.text.contentassist.CompletionProposal;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.jface.text.quickassist.IQuickAssistInvocationContext;
import org.eclipse.jface.text.quickassist.IQuickAssistProcessor;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModel;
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

    private static final Predicate<Annotation> IS_PROBLEM = annotation -> "edt".equals(annotation.getType());

    private final SonarTextHover hover = new SonarTextHover(IS_PROBLEM);

    private final IFile file = ResourcesPlugin.getWorkspace().getRoot().getProject("editor-issue-test")
        .getFile("a.bsl");

    private final FakeEditor editor = new FakeEditor(file, TEXT);

    private final MergedIssue minor = IssueSamples.live("minor", 1, TEXT);

    private final MergedIssue blocker =
        IssueSamples.issue("blocker", SonarSeverity.BLOCKER, IssuePlace.REPORTED, 1, null, null);

    @Test
    public void theHoverShowsTheMostSevereIssueFirst()
    {
        add(new SonarAnnotation(file, minor), 0, 18);
        add(new SonarAnnotation(file, blocker), 7, 9);
        add(new Annotation("folding", false, "no problem"), 0, 20);

        HoverContent content = contentAt(8);

        assertEquals(List.of("blocker", "minor"), content.issues().stream().map(EditorIssue::key).toList());
        assertEquals(List.of(), content.others());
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

        assertNull(contentAt(8));
    }

    @Test
    public void whereEdtHasAProblemItsHoverWithTheQuickFixesStays()
    {
        add(new SonarAnnotation(file, minor), 0, 18);
        add(new Annotation("edt", false, "error of EDT"), 7, 3);

        assertNull(hover.getHoverRegion(viewer(), 8));
        assertNotNull("next to the problem", hover.getHoverRegion(viewer(), 10));
        assertNotNull(hover.getHoverRegion(viewer(), 6));
    }

    @Test
    public void aProblemOfAnEarlierLineIsNamedBecauseTheHoverOfEdtDoesNotShowIt()
    {
        int line = TEXT.indexOf("Б");
        add(new SonarAnnotation(file, minor), line, 6);
        add(new Annotation("edt", false, "error of EDT"), 0, TEXT.length());

        assertEquals(List.of("error of EDT"), contentAt(line).others());
    }

    @Test
    public void theHoverKeepsThePlaceOfTheMouse()
    {
        add(new SonarAnnotation(file, minor), 0, 10);
        add(new SonarAnnotation(file, blocker), 5, 15);

        IRegion region = hover.getHoverRegion(viewer(), 8);

        assertEquals(new Region(0, 10), region);
        assertEquals(List.of("blocker", "minor"), keys(hover.getHoverInfo2(viewer(), region)));
    }

    @Test
    public void theCharacterAfterAnUnderlinedTextIsNotPartOfIt()
    {
        add(new SonarAnnotation(file, minor), 0, 6);
        add(new SonarAnnotation(file, blocker), 6, 4);
        add(new SonarAnnotation(file, minor), 15, 0);

        assertEquals(List.of("minor"), keys(contentAt(5)));
        assertEquals(List.of("blocker"), keys(contentAt(6)));
        assertNull(contentAt(10));
        assertEquals("an empty range has its own offset", List.of("minor"), keys(contentAt(15)));
    }

    @Test
    public void aFailureLeavesTheEditorAsItIs()
    {
        ISourceViewer broken = viewer(() ->
        {
            throw new IllegalStateException("broken");
        });
        assertNull(hover.getHoverRegion(broken, 0));
        assertNull(hover.getHoverInfo2(broken, new Region(0, 1)));

        ICompletionProposal other = new CompletionProposal("x", 0, 0, 0);
        assertArrayEquals(new ICompletionProposal[] { other }, new SonarQuickAssistProcessor(original(other))
            .computeQuickAssistProposals(new TextInvocationContext(broken, 0, 0)));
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
    public void aFailureOfTheEditorsQuickFixesLeavesOurs()
    {
        add(new SonarAnnotation(file, minor), 0, 6);
        SonarQuickAssistProcessor processor = new SonarQuickAssistProcessor(broken());
        List<String> logged = new ArrayList<>();
        ILogListener listener = (status, plugin) -> logged.add(status.getMessage());
        Platform.addLogListener(listener);
        try
        {
            for (int round = 0; round < 2; round++)
            {
                assertArrayEquals(new String[] { NLS.bind(Messages.IssueAction_Suppress, "Rule"),
                    NLS.bind(Messages.IssueAction_DescribeRule, "Rule"), Messages.IssueAction_ShowInList },
                    labels(processor.computeQuickAssistProposals(contextAt(0))));
                assertNull("another line", processor.computeQuickAssistProposals(contextAt(TEXT.length() - 2)));
                assertTrue(processor.canFix(new SonarAnnotation(file, minor)));
                assertFalse(processor.canFix(new Annotation("edt", false, "error of EDT")));
                assertFalse(processor.canAssist(contextAt(0)));
                assertNull(processor.getErrorMessage());
            }
        }
        finally
        {
            Platform.removeLogListener(listener);
        }
        assertEquals("logged once", 1, logged.stream().filter(message -> message.contains("broken fixes")).count());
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

    private HoverContent contentAt(int offset)
    {
        return HoverContent.at(editor.model, editor.document, offset, IS_PROBLEM);
    }

    private static List<String> keys(Object content)
    {
        return ((HoverContent)content).issues().stream().map(EditorIssue::key).toList();
    }

    private IQuickAssistInvocationContext contextAt(int offset)
    {
        return new TextInvocationContext(viewer(), offset, 0);
    }

    private ISourceViewer viewer()
    {
        return viewer(() -> editor.model);
    }

    private ISourceViewer viewer(Supplier<IAnnotationModel> model)
    {
        return (ISourceViewer)Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] { ISourceViewer.class }, (proxy, method, arguments) -> switch (method.getName())
            {
                case "getAnnotationModel" -> model.get();
                case "getDocument" -> editor.document;
                default -> null;
            });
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

    /** Fails whatever it is asked. */
    private static IQuickAssistProcessor broken()
    {
        return (IQuickAssistProcessor)Proxy.newProxyInstance(EditorIssueTest.class.getClassLoader(),
            new Class<?>[] { IQuickAssistProcessor.class }, (proxy, method, arguments) ->
            {
                throw new NullPointerException("broken fixes");
            });
    }

    private static String[] labels(ICompletionProposal[] proposals)
    {
        return Stream.of(proposals).map(ICompletionProposal::getDisplayString).toArray(String[]::new);
    }
}
