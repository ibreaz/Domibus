package eu.domibus.api.message;

import org.w3c.dom.Element;

import java.util.List;

/**
 * @author Breaz Ionut
 * @since 5.1.10
 */
public interface MessageHeaderService {

    /**
     * Removes attributes that CXF has inherited from the SOAP Header element into its child elements.
     * <p>
     * CXF sometimes propagates attributes declared on the {@code <S:Header>} element down to each of
     * its direct children. Those extra attributes are not present in the original wire XML and
     * therefore corrupt the digest/signature verification performed by WSS4J.
     * </p>
     * <p>
     * The method uses {@code rawXMLMessage} as the canonical source of truth. For every element in
     * {@code cxfHeaderElements} it locates the corresponding child element inside the raw SOAP Header
     * and removes any attribute that exists in the CXF representation but is absent from the raw one.
     * Namespace-declaration attributes ({@code xmlns} / {@code xmlns:prefix}) are never removed.
     * </p>
     *
     * @param cxfHeaderElements the list of header child {@link Element}s as seen by CXF after parsing
     * @param rawXMLMessage     the original raw SOAP XML string stored under {@code RAW_MESSAGE_XML};
     *                          used to determine which attributes were actually present on the wire
     */
    void removeInheritedHeaderAttributes(List<Element> cxfHeaderElements, String rawXMLMessage);

    /**
     * Returns true if at least one element in the list has a non-namespace attribute.
     * Used as a fast guard to avoid unnecessary XML parsing.
     */
    boolean anyElementHasNonNamespaceAttributes(List<Element> elements);
}
