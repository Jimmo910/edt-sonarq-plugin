/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.editors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.jface.text.contentassist.IContextInformation;
import org.eclipse.jface.text.quickassist.IQuickAssistInvocationContext;
import org.eclipse.jface.text.quickassist.IQuickAssistProcessor;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.ISourceViewer;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;

import ru.jimmo.edt.sonarq.core.suppress.BslSuppression;
import ru.jimmo.edt.sonarq.ui.Messages;

/**
 * Offers the actions for SonarQube issues after the quick fixes of the editor.
 *
 * <p>The quick fixes of EDT only know annotations and markers of Xtext, so those of other plug-ins need this. When
 * the additions fail, the editor offers exactly what it offers without them. When the processor of the editor fails,
 * the additions are still offered.
 */
final class SonarQuickAssistProcessor implements IQuickAssistProcessor
{
    private final IQuickAssistProcessor original;

    /**
     * @param original the processor of the editor, may be {@code null}
     */
    SonarQuickAssistProcessor(IQuickAssistProcessor original)
    {
        this.original = original;
    }

    /**
     * @return the processor of the editor, may be {@code null}
     */
    IQuickAssistProcessor original()
    {
        return original;
    }

    @Override
    public String getErrorMessage()
    {
        return ask(IQuickAssistProcessor::getErrorMessage, null);
    }

    @Override
    public boolean canFix(Annotation annotation)
    {
        return isIssue(annotation) || ask(processor -> processor.canFix(annotation), false);
    }

    @Override
    public boolean canAssist(IQuickAssistInvocationContext context)
    {
        return ask(processor -> processor.canAssist(context), false);
    }

    @Override
    public ICompletionProposal[] computeQuickAssistProposals(IQuickAssistInvocationContext context)
    {
        // Collected first, because the original processor may move the selection to its own problem.
        List<ICompletionProposal> added = proposalsAt(context);
        ICompletionProposal[] own = ask(processor -> processor.computeQuickAssistProposals(context), null);
        if (added.isEmpty())
        {
            return own;
        }
        List<ICompletionProposal> proposals = new ArrayList<>();
        if (own != null)
        {
            proposals.addAll(Arrays.asList(own));
        }
        proposals.addAll(added);
        return proposals.toArray(ICompletionProposal[]::new);
    }

    /** Asks the processor of the editor. A failure in it counts as no answer and is logged once. */
    private <T> T ask(Function<IQuickAssistProcessor, T> question, T noAnswer)
    {
        if (original == null)
        {
            return noAnswer;
        }
        try
        {
            return question.apply(original);
        }
        catch (RuntimeException | LinkageError e)
        {
            FailureLog.log(original.getClass(), e);
            return noAnswer;
        }
    }

    private static boolean isIssue(Annotation annotation)
    {
        try
        {
            return !annotation.isMarkedDeleted() && EditorIssue.of(annotation) != null;
        }
        catch (RuntimeException | LinkageError e)
        {
            FailureLog.log(SonarQuickAssistProcessor.class, e);
            return false;
        }
    }

    /** Never fails, so that the quick fixes of the editor stay available. */
    private static List<ICompletionProposal> proposalsAt(IQuickAssistInvocationContext context)
    {
        try
        {
            ISourceViewer viewer = context.getSourceViewer();
            if (viewer == null || viewer.getAnnotationModel() == null)
            {
                return List.of();
            }
            return EditorIssue.near(viewer.getAnnotationModel(), viewer.getDocument(), context.getOffset()).stream()
                .flatMap(issue -> proposalsFor(issue).stream()).toList();
        }
        catch (RuntimeException | LinkageError e)
        {
            FailureLog.log(SonarQuickAssistProcessor.class, e);
            return List.of();
        }
    }

    private static List<ICompletionProposal> proposalsFor(EditorIssue issue)
    {
        String rule = BslSuppression.bareRuleKey(issue.ruleKey());
        List<ICompletionProposal> proposals = new ArrayList<>();
        if (issue.canSuppress())
        {
            proposals.add(new ActionProposal(NLS.bind(Messages.IssueAction_Suppress, rule), issue.message(),
                () -> IssueActions.suppress(issue)));
        }
        proposals.add(new ActionProposal(NLS.bind(Messages.IssueAction_DescribeRule, rule), issue.message(),
            () -> IssueActions.describeRule(issue)));
        proposals.add(new ActionProposal(Messages.IssueAction_ShowInList, issue.message(),
            () -> IssueActions.showInList(issue)));
        return proposals;
    }

    /** A proposal that runs an action instead of inserting a text. */
    private static final class ActionProposal implements ICompletionProposal
    {
        private final String label;

        private final String description;

        private final Runnable action;

        ActionProposal(String label, String description, Runnable action)
        {
            this.label = label;
            this.description = description;
            this.action = action;
        }

        @Override
        public void apply(IDocument document)
        {
            action.run();
        }

        @Override
        public Point getSelection(IDocument document)
        {
            return null;
        }

        @Override
        public String getAdditionalProposalInfo()
        {
            // Shown as HTML.
            return description.replace("&", "&amp;") //$NON-NLS-1$ //$NON-NLS-2$
                .replace("<", "&lt;"); //$NON-NLS-1$ //$NON-NLS-2$
        }

        @Override
        public String getDisplayString()
        {
            return label;
        }

        @Override
        public Image getImage()
        {
            return IssueImages.of(null);
        }

        @Override
        public IContextInformation getContextInformation()
        {
            return null;
        }
    }
}
