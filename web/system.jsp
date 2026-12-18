<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "System information"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{adminBean.readySystem}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="System information is not available." styleClass="empty" rendered="#{empty adminBean.systemHtml}"/>
<h:outputText value="#{adminBean.systemHtml}" escape="false" rendered="#{not empty adminBean.systemHtml}"/>
<%@ include file="/includes/footer.jspf" %>
</f:view>
