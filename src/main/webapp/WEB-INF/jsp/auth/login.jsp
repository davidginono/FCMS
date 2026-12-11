<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="ui" tagdir="/WEB-INF/tags" %>
<!doctype html>
<html lang="${pageContext.response.locale.language}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>FCMS</title>
<link rel="stylesheet" href="<c:url value='/css/app.css'/>">
<link rel="stylesheet" href="<c:url value='/css/workspaces.css?v=20261206-login'/>">
<script defer src="<c:url value='/js/password-visibility.js?v=20261116-password-eye1'/>"></script>
<link rel="stylesheet" href="<c:url value='/css/notifications.css?v=20261117-cloudscape-notices1'/>">
<c:if test="${not empty resourceNotice}">
<script defer src="<c:url value='/js/app.js?v=20261119-breadcrumbs'/>"></script>
</c:if>
</head>
<body>
<main class="app-auth-shell" id="main-content" tabindex="-1">
<section class="app-auth-card fcms-login">
<h1 class="app-auth-title">FCMS · <spring:message code="auth.title" /></h1>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/resource-notice.jspf" %>
<c:if test="${param.expired != null}">
<div class="fcms-alert" data-message-type="warning" role="alert">
<spring:message code="auth.sessionExpired" />
</div>
</c:if>
<c:if test="${param.error!=null}">
<div class="fcms-alert" role="alert">
<spring:message code="auth.failed" />
</div>
</c:if>
<c:if test="${param.logout!=null}">
<div class="fcms-alert" data-message-type="success" role="status">
<spring:message code="auth.loggedOut" />
</div>
</c:if>
<c:if test="${param.passwordChanged!=null}">
<div class="fcms-alert" data-message-type="success" role="status">
<spring:message code="auth.changed" />
</div>
</c:if>
<form method="post" action="<c:url value='/login'/>">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
<div class="fcms-field">
<label for="email">
<spring:message code="common.email" />
</label>
<input type="email" id="email" name="email" maxlength="100" required autocomplete="username">
</div>
<div class="fcms-field">
<label for="password">
<spring:message code="common.password" />
</label>
<div class="fcms-password-control" data-password-visibility>
<input type="password" id="password" name="password" required autocomplete="current-password">
<ui:passwordToggle inputId="password" />
</div>
</div>
<div class="fcms-form-actions">
<a href="<c:url value='/password/forgot'/>"><spring:message code="password.forgot" /></a>
<button class="app-btn btn-launch" type="submit"><spring:message code="auth.signIn" /></button>
</div>
</form>
<c:url value="/login" var="englishLogin">
<c:param name="lang" value="en"/>
<c:if test="${param.expired != null}"><c:param name="expired" value="1"/></c:if>
</c:url>
<c:url value="/login" var="swahiliLogin">
<c:param name="lang" value="sw"/>
<c:if test="${param.expired != null}"><c:param name="expired" value="1"/></c:if>
</c:url>
<div class="fcms-login-languages">
<a lang="en" hreflang="en" aria-current="${pageContext.response.locale.language eq 'en'}" href="<c:out value='${englishLogin}'/>">English</a>
<a lang="sw" hreflang="sw" aria-current="${pageContext.response.locale.language eq 'sw'}" href="<c:out value='${swahiliLogin}'/>">Kiswahili</a>
</div>
</section>
</main>
</body>
</html>
