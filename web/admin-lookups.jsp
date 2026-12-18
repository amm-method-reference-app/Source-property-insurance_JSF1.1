<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Lookup values"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{adminBean.readyLookups}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:form id="typeForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="lkType" value="Lookup type"/>
<h:selectOneMenu id="lkType" value="#{adminBean.lookupType}">
<f:selectItems value="#{adminBean.lookupTypeItems}"/>
</h:selectOneMenu>
<h:commandButton id="show" value="Show" action="#{adminBean.showLookups}" styleClass="btn"/>
</h:form>

<h:outputText value="This type has no values." styleClass="empty" rendered="#{empty adminBean.lookups}"/>
<h:dataTable id="lookups" value="#{adminBean.lookups}" var="l" styleClass="grid" rowClasses="odd,even" rendered="#{not empty adminBean.lookups}">
<h:column>
<f:facet name="header"><h:outputText value="Code"/></f:facet>
<h:outputText value="#{l['lookup_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Label"/></f:facet>
<h:outputText value="#{l['label']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Sort order"/></f:facet>
<h:outputText value="#{l['sort_order']}" styleClass="num"/>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['admin.manage']}">
<h:outputText value="Add or change a value (uses the type chosen above)" styleClass="sec"/>
<h:form id="saveForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="svCode" value="Code"/>
<h:inputText id="svCode" value="#{adminBean.lookupForm['code']}" size="20" maxlength="20"/>
<h:outputLabel for="svLabel" value="Label"/>
<h:inputText id="svLabel" value="#{adminBean.lookupForm['label']}" size="40" maxlength="80"/>
<h:outputLabel for="svSort" value="Sort order (0 to 9999)"/>
<h:inputText id="svSort" value="#{adminBean.lookupForm['sort_order']}" size="6" maxlength="4"/>
</h:panelGrid>
<h:commandButton id="save" value="Save the value" action="#{adminBean.saveLookup}" styleClass="btn"/>
</h:form>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
