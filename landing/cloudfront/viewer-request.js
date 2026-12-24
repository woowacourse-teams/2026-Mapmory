// CloudFront Function (cloudfront-js-2.0), viewer-request
function queryString(q) {
  var out = [];
  Object.keys(q).forEach(function (k) {
    var v = q[k];
    (v.multiValue || [v]).forEach(function (x) { out.push(x.value === '' ? k : k + '=' + x.value); });
  });
  return out.length ? '?' + out.join('&') : '';
}
function redirect(code, text, to) {
  return { statusCode: code, statusDescription: text, headers: { location: { value: to } } };
}
function handler(event) {
  var r = event.request, uri = r.uri, qs = queryString(r.querystring);
  var host = r.headers.host ? r.headers.host.value : '';
  if (host === 'www.map-mory.com') return redirect(301, 'Moved Permanently', 'https://map-mory.com' + uri + qs);
  if (/^\/(recap|trips)(\/|$)/.test(uri)) return redirect(301, 'Moved Permanently', '/');
  if (uri === '/invite') return redirect(308, 'Permanent Redirect', '/invite/' + qs);
  // 초대 토큰은 S3로 보내지 않는다. 모든 초대 링크는 같은 정적 페이지를 본다.
  if (uri.indexOf('/invite/') === 0) { r.uri = '/invite/index.html'; r.querystring = {}; return r; }
  if (uri.charAt(uri.length - 1) === '/') r.uri = uri + 'index.html';
  return r;
}
