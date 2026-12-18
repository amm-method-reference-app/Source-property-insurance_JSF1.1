<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Documents and letters"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{documentBean.readyDocuments}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Choose a customer" styleClass="sec"/>
<h:form id="findForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="fNo" value="Customer number"/>
<h:inputText id="fNo" value="#{documentBean.lookupForm['customer_no']}" size="14" maxlength="12"/>
<h:commandButton id="find" value="Show" action="#{documentBean.find}" styleClass="btn"/>
</h:form>

<h:outputText value="No customer is chosen. Enter a customer number, or open a customer and follow the documents link." styleClass="empty" rendered="#{documentBean.customerId == ''}"/>

<h:panelGroup rendered="#{documentBean.customerId != ''}">
<h:outputText value="Documents" styleClass="sec"/>
<h:outputText value="This customer has no documents." styleClass="empty" rendered="#{empty documentBean.documents}"/>
<h:dataTable id="docs" value="#{documentBean.documents}" var="d" styleClass="grid" rowClasses="odd,even" rendered="#{not empty documentBean.documents}">
<h:column>
<f:facet name="header"><h:outputText value="File"/></f:facet>
<h:outputLink value="export">
<f:param name="doc" value="#{d['document_id']}"/>
<h:outputText value="#{d['file_name']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Type"/></f:facet>
<h:outputText value="#{d['content_type']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Bytes"/></f:facet>
<h:outputText value="#{d['size_bytes']}" styleClass="num"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Claim"/></f:facet>
<h:outputText value="#{d['claim_id']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Uploaded"/></f:facet>
<h:outputText value="#{d['uploaded_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="By"/></f:facet>
<h:outputText value="#{d['uploaded_by']}"/>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['document.write']}">
<h:outputText value="Upload a document" styleClass="sec"/>
<%-- JSF 1.1 has no file upload component: this is a plain multipart form that posts to the upload servlet. --%>
<h:outputText value="#{documentBean.uploadHtml}" escape="false"/>
</h:panelGroup>

<h:panelGroup rendered="#{sessionBean.perm['document.write']}">
<h:outputText value="Create a letter from a template" styleClass="sec"/>
<h:form id="letterForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="ltTpl" value="Template"/>
<h:selectOneMenu id="ltTpl" value="#{documentBean.letterForm['template_code']}">
<f:selectItems value="#{documentBean.templateItems}"/>
</h:selectOneMenu>
<h:commandButton id="letter" value="Create the letter" action="#{documentBean.renderLetter}" styleClass="btn"/>
</h:form>
</h:panelGroup>

<h:outputText value="Correspondence" styleClass="sec"/>
<h:outputText value="No letters have been created for this customer." styleClass="empty" rendered="#{empty documentBean.correspondence}"/>
<h:dataTable id="corr" value="#{documentBean.correspondence}" var="c" styleClass="grid" rowClasses="odd,even" rendered="#{not empty documentBean.correspondence}">
<h:column>
<f:facet name="header"><h:outputText value="Created"/></f:facet>
<h:outputText value="#{c['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Template"/></f:facet>
<h:outputText value="#{c['template_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Text"/></f:facet>
<h:outputText value="#{c['rendered_text']}" style="white-space: pre-wrap;"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="By"/></f:facet>
<h:outputText value="#{c['created_by']}"/>
</h:column>
</h:dataTable>
<h:outputLink value="customer.faces">
<f:param name="id" value="#{documentBean.customerId}"/>
<h:outputText value="Open the customer"/>
</h:outputLink>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
