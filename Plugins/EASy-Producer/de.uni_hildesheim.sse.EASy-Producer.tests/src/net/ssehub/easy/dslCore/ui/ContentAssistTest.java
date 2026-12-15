package net.ssehub.easy.dslCore.ui;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.swt.graphics.Point;
import org.eclipse.xtext.resource.IResourceFactory;
import org.eclipse.xtext.resource.XtextResource;
import org.eclipse.xtext.ui.IImageHelper;
import org.eclipse.xtext.ui.editor.contentassist.ContentAssistContext;
import org.eclipse.xtext.ui.editor.contentassist.ICompletionProposalAcceptor;
import org.eclipse.xtext.ui.editor.contentassist.IContentProposalProvider;
import org.junit.Assert;
import org.junit.Test;

import com.google.inject.Injector;

import de.uni_hildesheim.sse.vil.templatelang.ui.internal.TemplatelangActivator;
import de.uni_hildesheim.sse.vil.templatelang.ui.contentassist.TemplateLangProposalProvider;

/** Checks content assist through the Eclipse language injector. */
public class ContentAssistTest {

    /**
     * Checks that an empty nested block inherits variables from enclosing scopes.
     *
     * @throws IOException if the test template cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testNestedTemplateBody() throws IOException, ReflectiveOperationException {
        String text = String.join("\n",
            "template Demo() {",
            "    def main() {",
            "        String outer = \"outer\";",
            "        if (true) {",
            "            String parent = \"parent\";",
            "            if (true) {",
            "                |",
            "                String later = \"later\";",
            "            }",
            "        } else {",
            "            String sibling = \"sibling\";",
            "        }",
            "    }",
            "}");
        Document document = new Document(text.replace("|", ""));
        List<String> proposals = getProposals(document, text.indexOf('|')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertTrue(proposals.toString(), proposals.contains("outer : String"));
        Assert.assertTrue(proposals.toString(), proposals.contains("parent : String"));
        Assert.assertFalse(proposals.toString(), proposals.contains("later : String"));
        Assert.assertFalse(proposals.toString(), proposals.contains("sibling : String"));
    }

    /**
     * Checks the typed prefix in an incomplete nested statement.
     *
     * @throws IOException if the test template cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIncompleteNestedStatement() throws IOException, ReflectiveOperationException {
        String text = "template Demo() { def main() { String outer; if (true) { ou| } } }";
        Document document = new Document(text.replace("|", ""));
        List<ICompletionProposal> proposals = getProposals(document, text.indexOf('|'));
        Assert.assertEquals(1, proposals.size());
        Assert.assertEquals("outer : String", proposals.get(0).getDisplayString());
        proposals.get(0).apply(document);
        Assert.assertEquals(text.replace("ou|", "outer"), document.get());
    }

    /**
     * Collects proposals from the VTL editor's bound context factory and provider.
     *
     * @param document the template text
     * @param offset the cursor offset
     * @return the completion proposals
     * @throws IOException if the test resource cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    private static List<ICompletionProposal> getProposals(Document document, int offset)
        throws IOException, ReflectiveOperationException {
        Injector injector = TemplatelangActivator.getInstance().getInjector(
            TemplatelangActivator.DE_UNI_HILDESHEIM_SSE_VIL_TEMPLATELANG_TEMPLATELANG);
        IResourceFactory resources = injector.getInstance(IResourceFactory.class);
        XtextResource resource = (XtextResource) resources.createResource(URI.createURI("memory:/Demo.vtl"));
        resource.load(new ByteArrayInputStream(document.get().getBytes(StandardCharsets.UTF_8)), Map.of());
        ContentAssistContext.Factory factory = injector.getInstance(ContentAssistContext.Factory.class);
        ContentAssistContext[] contexts = factory.create(createViewer(document, offset), offset, resource);
        IContentProposalProvider provider = injector.getInstance(IContentProposalProvider.class);
        Field images = TemplateLangProposalProvider.class.getDeclaredField("imageHelper");
        images.setAccessible(true);
        images.set(provider, new IImageHelper.NullImageHelper());
        List<ICompletionProposal> proposals = new ArrayList<>();
        ICompletionProposalAcceptor acceptor = new ICompletionProposalAcceptor() {
            @Override
            public void accept(ICompletionProposal proposal) {
                proposals.add(proposal);
            }

            @Override
            public boolean canAcceptMoreProposals() {
                return true;
            }
        };
        for (ContentAssistContext context : contexts) {
            provider.createProposals(context, acceptor);
        }
        return proposals;
    }

    /**
     * Provides the document and selection required by the context factory.
     *
     * @param document the parsed text
     * @param offset the cursor offset
     * @return the viewer
     */
    private static ITextViewer createViewer(Document document, int offset) {
        return (ITextViewer) Proxy.newProxyInstance(ITextViewer.class.getClassLoader(),
            new Class<?>[] {ITextViewer.class}, (proxy, method, args) -> {
                if ("getDocument".equals(method.getName())) {
                    return document;
                }
                if ("getSelectedRange".equals(method.getName())) {
                    return new Point(offset, 0);
                }
                throw new UnsupportedOperationException(method.getName());
            });
    }
}
