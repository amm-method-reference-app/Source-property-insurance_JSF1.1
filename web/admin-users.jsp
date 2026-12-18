<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Users"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{adminBean.readyUsers}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Users" styleClass="sec"/>
<h:outputText value="There are no users to show." styleClass="empty" rendered="#{empty adminBean.users}"/>
<h:form id="userList" rendered="#{not empty adminBean.users}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:dataTable id="users" value="#{adminBean.users}" var="u" styleClass="grid" rowClasses="odd,even">
<h:column>
<f:facet name="header"><h:outputText value="User name"/></f:facet>
<h:outputText value="#{u['username']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Full name"/></f:facet>
<h:outputText value="#{u['full_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Role"/></f:facet>
<h:outputText value="#{u['role_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Active"/></f:facet>
<h:outputText value="#{u['active_flag']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Failed sign-ins"/></f:facet>
<h:outputText value="#{u['failed_count']}" styleClass="num"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Locked until"/></f:facet>
<h:outputText value="#{u['locked_until']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Actions"/></f:facet>
<h:commandLink id="activate" action="#{adminBean.activate}" styleClass="btn row-btn">
<f:param name="user" value="#{u['username']}"/>
<h:outputText value="Activate"/>
</h:commandLink>
<h:commandLink id="deactivate" action="#{adminBean.deactivate}" styleClass="btn btn-danger row-btn">
<f:param name="user" value="#{u['username']}"/>
<h:outputText value="Deactivate"/>
</h:commandLink>
<h:commandLink id="unlock" action="#{adminBean.unlock}" styleClass="btn btn-alt row-btn">
<f:param name="user" value="#{u['username']}"/>
<h:outputText value="Unlock"/>
</h:commandLink>
</h:column>
</h:dataTable>
</h:form>

<h:outputText value="Add a user" styleClass="sec"/>
<h:form id="createForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="cuName" value="User name"/>
<h:inputText id="cuName" value="#{adminBean.userForm['username']}" size="24" maxlength="40"/>
<h:outputLabel for="cuFull" value="Full name"/>
<h:inputText id="cuFull" value="#{adminBean.userForm['full_name']}" size="34" maxlength="80"/>
<h:outputLabel for="cuRole" value="Role"/>
<h:selectOneMenu id="cuRole" value="#{adminBean.userForm['role_code']}">
<f:selectItems value="#{adminBean.roleItems}"/>
</h:selectOneMenu>
<h:outputLabel for="cuPw" value="Initial password"/>
<h:inputSecret id="cuPw" value="#{adminBean.userForm['password']}" size="24" maxlength="100" redisplay="false"/>
</h:panelGrid>
<h:commandButton id="create" value="Create the user" action="#{adminBean.createUser}" styleClass="btn"/>
</h:form>

<h:outputText value="Reset a password" styleClass="sec"/>
<h:form id="resetForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="rsName" value="User name"/>
<h:inputText id="rsName" value="#{adminBean.resetForm['username']}" size="24" maxlength="40"/>
<h:outputLabel for="rsPw" value="New password"/>
<h:inputSecret id="rsPw" value="#{adminBean.resetForm['password']}" size="24" maxlength="100" redisplay="false"/>
</h:panelGrid>
<h:commandButton id="reset" value="Reset the password" action="#{adminBean.resetPassword}" styleClass="btn"/>
</h:form>
<%@ include file="/includes/footer.jspf" %>
</f:view>
