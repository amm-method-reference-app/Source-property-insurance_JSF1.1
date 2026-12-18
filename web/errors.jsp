<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Error log"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{adminBean.readyErrors}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="The application error log is empty." styleClass="empty" rendered="#{empty adminBean.errors}"/>
<div class="overflow">
<h:dataTable id="errors" value="#{adminBean.errors}" var="e" styleClass="grid" rowClasses="odd,even" rendered="#{not empty adminBean.errors}">
<h:column>
<f:facet name="header"><h:outputText value="Id"/></f:facet>
<h:outputText value="#{e['error_id']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="When"/></f:facet>
<h:outputText value="#{e['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Source"/></f:facet>
<h:outputText value="#{e['source']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Message"/></f:facet>
<h:outputText value="#{e['message']}"/>
</h:column>
</h:dataTable>
</div>
<%@ include file="/includes/footer.jspf" %>
</f:view>
