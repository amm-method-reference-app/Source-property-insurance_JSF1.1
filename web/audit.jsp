<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Audit trail"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:form id="auditSearch">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="auUser" value="User name"/>
<h:inputText id="auUser" value="#{adminBean.auditForm['user_name']}" size="20" maxlength="40"/>
<h:outputLabel for="auAction" value="Action code"/>
<h:inputText id="auAction" value="#{adminBean.auditForm['action_code']}" size="24" maxlength="40"/>
<h:outputLabel for="auEntity" value="Entity type"/>
<h:inputText id="auEntity" value="#{adminBean.auditForm['entity_type']}" size="20" maxlength="40"/>
<h:outputLabel for="auOutcome" value="Outcome"/>
<h:selectOneMenu id="auOutcome" value="#{adminBean.auditForm['outcome']}">
<f:selectItems value="#{adminBean.outcomeItems}"/>
</h:selectOneMenu>
<h:outputLabel for="auFrom" value="From (yyyy-mm-dd)"/>
<h:inputText id="auFrom" value="#{adminBean.auditForm['from']}" size="12" maxlength="10"/>
<h:outputLabel for="auTo" value="To (yyyy-mm-dd)"/>
<h:inputText id="auTo" value="#{adminBean.auditForm['to']}" size="12" maxlength="10"/>
</h:panelGrid>
<h:commandButton id="search" value="Search the audit trail" action="#{adminBean.searchAudit}" styleClass="btn"/>
</h:form>

<h:outputText value="No audit entries match these filters." styleClass="empty" rendered="#{adminBean.auditSearched and empty adminBean.auditRows}"/>
<div class="overflow">
<h:dataTable id="audit" value="#{adminBean.auditRows}" var="a" styleClass="grid" rowClasses="odd,even" rendered="#{not empty adminBean.auditRows}">
<h:column>
<f:facet name="header"><h:outputText value="When"/></f:facet>
<h:outputText value="#{a['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="User"/></f:facet>
<h:outputText value="#{a['user_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Action"/></f:facet>
<h:outputText value="#{a['action_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Entity"/></f:facet>
<h:outputText value="#{a['entity_type']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Entity id"/></f:facet>
<h:outputText value="#{a['entity_id']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Outcome"/></f:facet>
<h:outputText value="#{a['outcome']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Detail"/></f:facet>
<h:outputText value="#{a['detail']}"/>
</h:column>
</h:dataTable>
</div>
<%@ include file="/includes/footer.jspf" %>
</f:view>
