import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";

const source = readFileSync(new URL("../cloudfront/viewer-request.js", import.meta.url), "utf8");
const handler = new Function(`${source}; return handler;`)();
const request = (uri, { host = "map-mory.com", querystring = {} } = {}) =>
  handler({ request: { uri, headers: { host: { value: host } }, querystring } });

test("모든 초대 링크는 토큰 없이 같은 정적 페이지를 본다", () => {
  const result = request("/invite/secret-token", { querystring: { a: { value: "1" } } });
  assert.equal(result.uri, "/invite/index.html");
  assert.deepEqual(result.querystring, {});
});

test("www는 경로와 쿼리를 유지한 채 대표 주소로 이동한다", () => {
  const result = request("/invite/t", { host: "www.map-mory.com", querystring: { utm: { value: "x" } } });
  assert.equal(result.statusCode, 301);
  assert.equal(result.headers.location.value, "https://map-mory.com/invite/t?utm=x");
});

test("없앤 실험 페이지는 랜딩으로 보내고 나머지 주소는 그대로 둔다", () => {
  assert.equal(request("/recap/").headers.location.value, "/");
  assert.equal(request("/trips").headers.location.value, "/");
  assert.equal(request("/").uri, "/index.html");
  assert.equal(request("/.well-known/assetlinks.json").uri, "/.well-known/assetlinks.json");
});
