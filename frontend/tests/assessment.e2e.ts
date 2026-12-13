import { expect, test, type APIRequestContext } from "@playwright/test";

async function mutation(request: APIRequestContext, path: string, data: unknown, method="POST", expected=200) {
  const csrf = await (await request.get("/api/v1/auth/csrf")).json() as { header:string;token:string };
  const response = await request.fetch("/api/v1"+path,{ method,data,headers:{[csrf.header]:csrf.token} });
  expect(response.status(),await response.text()).toBe(expected);
  return response;
}

const password = process.env.DAS_TEST_ADMIN_PASSWORD;
test.skip(!password,"一時環境の管理者パスワードが必要です");
test("ブラウザーで登録、採点、Excel取込、再確定、最終PDF出力",async ({page})=>{
  const request = page.request;
  const id = Date.now().toString();
  const className = "結合試験 "+id;
  await page.goto("/");
  await page.getByLabel("ユーザー名").fill(process.env.DAS_TEST_ADMIN_USER ?? "admin");
  await page.getByLabel("パスワード").fill(password!);
  await page.getByRole("button",{name:"ログイン",exact:true}).click();
  await expect(page.getByRole("heading",{name:"ダッシュボード",exact:true})).toBeVisible();

  await page.getByRole("button",{name:"設定・監査ログ",exact:true}).click();
  await page.getByLabel("クラス名").fill(className);
  await page.getByRole("button",{name:"クラスを登録",exact:true}).click();
  await expect(page.getByRole("status")).toHaveText("クラスを登録しました。");
  const classRows = await (await request.get("/api/v1/classes")).json() as { id:number;name:string;session_id:number;rubric_id:string }[];
  const school = classRows.find(row=>row.name===className)!;
  await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));

  await page.getByRole("button",{name:"学生管理",exact:true}).click();
  await page.getByLabel("学籍番号",{exact:true}).fill("E2E-01");
  await page.getByLabel("氏名",{exact:true}).fill("検証 太郎");
  await page.getByRole("button",{name:"登録",exact:true}).click();
  await expect(page.getByRole("cell",{name:"検証 太郎"})).toBeVisible();
  const [student] = await (await request.get(`/api/v1/students?classId=${school.id}`)).json() as {id:number}[];

  await page.getByRole("button",{name:"チーム・役職",exact:true}).click();
  await page.getByLabel("チーム名").fill("検証チーム");
  await page.getByLabel("アプリケーション名").fill("検証アプリ");
  await page.getByLabel("開発形式").selectOption("1");
  for (const code of ["PL","TL","DL","DBL","QAL"]) {
    await page.getByLabel(new RegExp("^"+code+" ·")).selectOption(String(student.id));
  }
  await page.getByRole("button",{name:"登録",exact:true}).click();
  await expect(page.getByRole("cell",{name:"検証チーム",exact:true})).toBeVisible();
  const [team]=await (await request.get(`/api/v1/classes/${school.id}/teams`)).json() as {id:number}[];

  await page.getByRole("button",{name:"提出物・評価根拠",exact:true}).click();
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
  await page.getByLabel("評価証拠名").fill("審査会確認記録");
  await page.getByLabel("確認内容").fill("合成の試験データで動作を確認しました。");
  await page.getByRole("button",{name:"評価証拠を登録"}).click();
  await expect(page.getByText("審査会確認記録",{exact:true})).toBeVisible();
  const [evidence]=await (await request.get(`/api/v1/evidence?teamId=${team.id}`)).json() as {id:number}[];
  const checks=await (await request.get(`/api/v1/deliverable-checks?teamId=${team.id}&rubricId=${school.rubric_id}`)).json();
  expect(checks).toHaveLength(61);

  await page.getByRole("button",{name:"評価入力",exact:true}).click();
  await expect(page.getByText("評価入力は最終審査で有効になります")).toBeVisible();
  await mutation(request,"/assessments/finalize",{sessionId:school.session_id,teamId:team.id,revision:0},"POST",409);
  const templateUrl=`/api/v1/assessments/import/template?sessionId=${school.session_id}&teamId=${team.id}`;
  expect((await request.get(templateUrl)).status()).toBe(409);

  await page.getByRole("button",{name:"設定・監査ログ",exact:true}).click();
  await page.getByLabel(className+"の最終審査を開始する").check();
  await page.getByRole("button",{name:"最終審査を開始",exact:true}).click();
  await expect(page.getByRole("status")).toHaveText("最終審査を開始しました。");

  await page.getByRole("button",{name:"評価入力",exact:true}).click();
  const [template]=await Promise.all([page.waitForEvent("download"),
    page.getByRole("link",{name:"評価入力用Excelテンプレートをダウンロード"}).click()]);
  expect(template.suggestedFilename()).toBe(`das-assessment-template-team-${team.id}.xlsx`);
  const {readFile}=await import("node:fs/promises");
  await page.getByLabel("評価のExcelファイル").setInputFiles({name:template.suggestedFilename(),
    mimeType:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",buffer:await readFile((await template.path())!)});
  await page.getByRole("button",{name:"読み込んで入力欄に反映"}).click();
  await expect(page.getByRole("region",{name:"Excelの読み込み結果"})).toContainText("テンプレートの未記入行 46 件");
  await page.getByRole("combobox",{name:"メンバー",exact:true}).selectOption(String(student.id));
  await page.getByRole("combobox",{name:"役職",exact:true}).selectOption("TL");
  await expect(page.getByRole("heading",{name:"TLの入力"})).toBeVisible();
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption("");
  await expect(page.getByRole("combobox",{name:"メンバー",exact:true})).toBeDisabled();
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
  await page.getByLabel("要件定義の評価",{exact:true}).selectOption("NOT_DONE");
  await page.getByLabel("要件定義の評価証拠",{exact:true}).selectOption(String(evidence.id));
  await page.getByLabel("要件定義の判断理由",{exact:true}).fill("未実施の記録を確認。");
  await page.getByRole("button",{name:"下書きを保存"}).click();
  await expect(page.getByRole("status")).toHaveText("評価の下書きを保存しました。");

  const assessmentPath=`/api/v1/assessments/teams/${team.id}?sessionId=${school.session_id}`;
  async function persistedRequirementGrade() {
    const response=await request.get(assessmentPath);
    expect(response.ok()).toBe(true);
    const assessment=await response.json() as {marks:{itemCode:string;grade:string}[]};
    return assessment.marks.find(mark=>mark.itemCode==="TEAM-01")?.grade;
  }
  const draft=await (await request.get(assessmentPath)).json();
  expect(draft.marks).toHaveLength(1);
  expect(draft.marks[0].points).toBe(0);
  expect(draft.result.summary).toBeNull();
  const marks=draft.items.map((item:{code:string;category:string})=>({
    studentKey:item.category==="TEAM"?0:student.id,itemCode:item.code,grade:"A",evidenceId:evidence.id,comment:"要件と動作の整合を確認。"
  }));
  const body={sessionId:school.session_id,teamId:team.id,revision:draft.revision,marks};
  await mutation(request,"/assessments/draft",body,"PUT");
  await mutation(request,"/assessments/draft",body,"PUT",409);
  await page.reload();
  await page.getByRole("button",{name:"評価入力",exact:true}).click();
  await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
  await expect(page.getByRole("img",{name:"検証チーム",exact:true})).toBeVisible();
  await expect(page.getByRole("img",{name:"チーム全体評価",exact:true})).toBeVisible();
  await page.getByLabel("講師総評",{exact:true}).fill("要件から動作まで講師が確認しました。");
  await page.getByRole("button",{name:"講師所見を保存",exact:true}).click();
  await expect(page.getByRole("status")).toHaveText("講師所見を保存しました。");
  page.once("dialog",dialog=>void dialog.accept());
  await page.getByRole("button",{name:"チーム評価を確定"}).click();
  await expect(page.getByRole("status")).toHaveText("評価を確定しました。");
  const final=await (await request.get(assessmentPath)).json();
  expect(final.finalized).toBe(true);
  expect(final.result.summary).toMatchObject({total:80,average:80,rank:"A"});

  await page.getByRole("button",{name:"レポート出力",exact:true}).click();
  await expect(page.getByRole("link",{name:"Excel",exact:true})).toBeVisible();
  await page.getByRole("button",{name:"ダッシュボード",exact:true}).click();
  await expect(page.getByRole("img",{name:"クラス総合",exact:true})).toBeVisible();
  await page.getByRole("button",{name:"総合評価・比較",exact:true}).click();
  await page.getByRole("combobox",{name:"役職",exact:true}).selectOption("TL");
  await expect(page.getByRole("img",{name:"TL担当者の確定点",exact:true})).toBeVisible();
  await page.getByRole("button",{name:"レポート出力",exact:true}).click();
  let excel:Buffer|undefined;
  for (const [extension,signature] of [["csv","\ufeffクラス"],["xlsx","PK"],["pdf","%PDF-"]]) {
    const output=await request.get(`/api/v1/reports/download?classId=${school.id}&sessionId=${school.session_id}&teamId=${team.id}&format=${extension}`,{timeout:45_000});
    expect(output.ok(),output.ok() ? extension : await output.text()).toBe(true);
    const bytes=await output.body();
    expect(bytes.toString("utf8",0,32)).toContain(signature);
    if(extension==="xlsx") excel=bytes;
    if(extension==="csv") expect(bytes.toString()).toContain("80.0,A");
    if(process.env.DAS_TEST_ARTIFACTS) {
      const fs=await import("node:fs/promises");
      await fs.writeFile(`${process.env.DAS_TEST_ARTIFACTS}/das-evaluation.${extension}`,bytes);
    }
  }
  const exportPath=`/api/v1/reports/download?classId=${school.id}&sessionId=${school.session_id}&teamId=${team.id}`;
  const jsonReport=await request.get(exportPath+"&format=json&role=TL");
  expect(jsonReport.status()).toBe(200);
  const roleReport=await jsonReport.json() as {students:{rows:unknown[][]};items:{rows:unknown[][]}};
  expect(roleReport.students.rows).toHaveLength(1);
  expect(roleReport.items.rows).toHaveLength(marks.filter((item:{itemCode:string})=>item.itemCode.startsWith("TL-")).length);
  const svgReport=await request.get(exportPath+"&format=svg");
  expect(svgReport.ok()).toBe(true);
  expect(await svgReport.text()).toContain("<svg");
  const pngReport=await request.get(exportPath+"&format=png",{timeout:45_000});
  expect(pngReport.ok()).toBe(true);
  expect((await pngReport.body()).subarray(0,8).toString("hex")).toBe("89504e470d0a1a0a");
  const zipReport=await request.get(exportPath+"&format=zip",{timeout:45_000});
  expect(zipReport.ok()).toBe(true);
  const zipBytes=await zipReport.body();
  expect(zipBytes.subarray(0,2).toString()).toBe("PK");
  expect(zipBytes.includes("das-evaluation.pdf")).toBe(true);
  const classBundle=await request.get(`/api/v1/reports/class-bundle?classId=${school.id}`,{timeout:45_000});
  expect(classBundle.ok()).toBe(true);
  expect((await classBundle.body()).includes(`class-${school.id}.pdf`)).toBe(true);

  await page.getByRole("button",{name:"評価入力",exact:true}).click();
  await expect(page.getByRole("link",{name:"最終レポートPDF",exact:true})).toBeVisible();
  await page.getByLabel("評価を再開する理由").fill("Excel読み込みの通し試験");
  await page.getByRole("button",{name:"評価を再開",exact:true}).click();
  const grade=page.getByLabel("要件定義の評価",{exact:true});
  await grade.selectOption("S");
  await page.getByRole("button",{name:"下書きを保存"}).click();
  await expect.poll(persistedRequirementGrade).toBe("S");
  await page.getByLabel("評価のExcelファイル").setInputFiles({
    name:"das-evaluation.xlsx",
    mimeType:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    buffer:excel!,
  });
  await page.getByRole("button",{name:"読み込んで入力欄に反映"}).click();
  await expect(page.getByRole("region",{name:"Excelの読み込み結果"})).toContainText("46項目");
  await expect(grade).toHaveValue("A");
  await page.getByRole("combobox",{name:"メンバー",exact:true}).selectOption(String(student.id));
  await expect(page.getByRole("img",{name:"個人開発評価",exact:true})).toBeVisible();
  await expect(page.getByRole("img",{name:"検証 太郎",exact:true})).toBeVisible();
  await page.getByRole("combobox",{name:"役職",exact:true}).selectOption("TL");
  await expect(page.getByLabel("技術選定・システム構成の評価",{exact:true})).toHaveValue("A");
  await expect(page.getByRole("img",{name:"TL",exact:true})).toBeVisible();
  await page.getByRole("button",{name:"下書きを保存"}).click();
  await expect.poll(persistedRequirementGrade).toBe("A");
  page.once("dialog",dialog=>void dialog.accept());
  await page.getByRole("button",{name:"チーム評価を確定"}).click();
  await expect(page.getByRole("status")).toHaveText("評価を確定しました。");
  const restored=await (await request.get(assessmentPath)).json();
  expect(restored.finalized).toBe(true);
  expect(restored.result.summary).toMatchObject({total:80,average:80,rank:"A"});
  const pdfLink=page.getByRole("link",{name:"最終レポートPDF",exact:true});
  const [download]=await Promise.all([page.waitForEvent("download"),pdfLink.click()]);
  expect(download.suggestedFilename()).toMatch(/\.pdf$/);
  const fs=await import("node:fs/promises");
  const pdf=await fs.readFile((await download.path())!);
  expect(pdf.subarray(0,5).toString()).toBe("%PDF-");
  if (process.env.DAS_TEST_ARTIFACTS) {
    await fs.writeFile(`${process.env.DAS_TEST_ARTIFACTS}/after-import-final.pdf`,pdf);
  }

  const teamIds=[team.id];
  for (const number of [2,3]) {
    const newStudent=await (await mutation(request,"/students",{classId:school.id,studentNumber:`E2E-0${number}`,name:`試験学生 ${number}`})).json();
    const newTeam=await (await mutation(request,"/teams",{classId:school.id,name:`試験チーム ${number}`,projectName:"帳票試験",format:1,
      members:[{studentId:newStudent.id,roles:["PL","TL","DL","DBL","QAL"]}]})).json();
    const newEvidence=await (await mutation(request,"/evidence",{teamId:newTeam.id,title:"帳票試験の根拠",notes:"合成の評価根拠"})).json();
    const target={sessionId:school.session_id,teamId:newTeam.id};
    const result=await (await request.get(`/api/v1/assessments/teams/${newTeam.id}?sessionId=${school.session_id}`)).json();
    await mutation(request,"/assessments/draft",{...target,revision:result.revision,marks:marks.map((mark:{studentKey:number;itemCode:string;grade:string})=>({
      ...mark,studentKey:mark.studentKey===0?0:newStudent.id,evidenceId:newEvidence.id,grade:mark.itemCode==="TEAM-01"?"C":mark.grade,
    }))},"PUT");
    await mutation(request,"/assessments/finalize",{...target,revision:result.revision+1});
    teamIds.push(newTeam.id);
  }
  await page.getByRole("button",{name:"レポート出力",exact:true}).click();
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption("");
  const studentResults=page.locator("section").filter({has:page.getByRole("heading",{name:"学生別結果",exact:true})});
  await expect(studentResults.getByRole("table")).toHaveCount(1);
  await expect(studentResults.getByRole("columnheader",{name:"チーム",exact:true})).toHaveCount(1);
  await expect(studentResults.getByRole("row")).toHaveCount(4);
  const picker=page.getByLabel("出力するチーム");
  await expect(picker.getByRole("option")).toHaveCount(3);
  await picker.selectOption(teamIds.slice(0,2).map(String));
  await expect(page.getByText("確定済みの学生 2 名を出力できます。",{exact:false})).toBeVisible();
  const selectedReport=await request.get((await page.getByRole("link",{name:"CSV",exact:true}).getAttribute("href"))!);
  expect(selectedReport.status()).toBe(200);
  const selectedCsv=await selectedReport.text();
  expect(selectedCsv).toContain("検証チーム");
  expect(selectedCsv).toContain("試験チーム 2");
  expect(selectedCsv).not.toContain("試験チーム 3");
  await picker.selectOption([]);
  const fullReport=await request.get((await page.getByRole("link",{name:"JSON",exact:true}).getAttribute("href"))!);
  expect(fullReport.status()).toBe(200);
  const full=await fullReport.json() as {analysis:{title:string;rows:unknown[][]}[]};
  expect(full.analysis.find(table=>table.title==="クラス集計")?.rows).toContainEqual(["確定済み学生数",3]);
  expect(full.analysis.find(table=>table.title==="クラス役職別平均")?.rows).toContainEqual(["TL",3,32]);
  expect(full.analysis.find(table=>table.title==="共通の不足と教育改善案")?.rows).toContainEqual([
    "TEAM-01","要件定義",2,3,53.3,expect.stringContaining("次年度の中間レビュー"),
  ]);

  const rosterClass="名簿試験 "+id;
  await page.getByRole("button",{name:"設定・監査ログ",exact:true}).click();
  await page.getByLabel("クラス名").fill(rosterClass);
  await page.getByRole("button",{name:"クラスを登録",exact:true}).click();
  await expect(page.getByLabel("クラス",{exact:true}).locator("option").filter({hasText:rosterClass})).toHaveCount(1);
  const rosterOption=page.getByLabel("クラス",{exact:true}).locator("option").filter({hasText:rosterClass});
  await page.getByLabel("クラス",{exact:true}).selectOption((await rosterOption.getAttribute("value"))!);
  await page.getByRole("button",{name:"学生管理",exact:true}).click();
  await page.getByLabel("学生名簿のExcelファイル").setInputFiles({
    name:"das-evaluation.xlsx",
    mimeType:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    buffer:excel!,
  });
  await page.getByRole("button",{name:"Excelを読み込む",exact:true}).click();
  await expect(page.getByText("1件の登録プレビュー")).toBeVisible();
  await page.getByRole("button",{name:"一括登録・更新",exact:true}).click();
  await expect(page.getByRole("cell",{name:"検証 太郎",exact:true})).toBeVisible();
});

test("誤登録を取り消せる箇所と関連データの保護",async ({page})=>{
  const request=page.request;
  await page.goto("/");
  await page.getByLabel("ユーザー名").fill(process.env.DAS_TEST_ADMIN_USER ?? "admin");
  await page.getByLabel("パスワード").fill(password!);
  await page.getByRole("button",{name:"ログイン",exact:true}).click();
  await expect(page.getByRole("heading",{name:"ダッシュボード",exact:true})).toBeVisible();
  const className="誤登録検証 "+Date.now();
  const school=await (await mutation(request,"/classes",{academicYear:2026,semester:"後期",name:className})).json();
  const student=await (await mutation(request,"/students",{classId:school.id,studentNumber:"001",name:"復元確認"})).json();
  async function openClass(section:string) {
    await page.reload();
    await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
    await page.getByRole("button",{name:section,exact:true}).click();
  }
  await openClass("学生管理");
  const studentRow=page.getByRole("row").filter({hasText:"復元確認"});
  await studentRow.getByRole("button",{name:"編集"}).click();
  page.once("dialog",dialog=>dialog.dismiss());
  await page.getByRole("button",{name:"学生を無効にする"}).click();
  await expect(studentRow.getByRole("cell",{name:"有効",exact:true})).toBeVisible();
  page.once("dialog",dialog=>dialog.accept());
  await page.getByRole("button",{name:"学生を無効にする"}).click();
  await expect(studentRow.getByRole("cell",{name:"無効",exact:true})).toBeVisible();
  await studentRow.getByRole("button",{name:"編集"}).click();
  await page.getByRole("button",{name:"学生を有効に戻す"}).click();
  await expect(studentRow.getByRole("cell",{name:"有効",exact:true})).toBeVisible();
  expect((await (await request.get(`/api/v1/students/${student.id}`)).json()).id).toBe(student.id);

  const teamInput={classId:school.id,name:"誤登録チーム",projectName:"検証",format:1,
    members:[{studentId:student.id,roles:["PL","TL","DL","DBL","QAL"]}]};
  const mistakenTeam=await (await mutation(request,"/teams",teamInput)).json();
  await mutation(request,`/students/${student.id}`,undefined,"DELETE",409);
  await openClass("チーム・役職");
  page.once("dialog",dialog=>dialog.accept());
  await page.getByRole("button",{name:"誤登録チームを削除"}).click();
  await expect(page.getByRole("cell",{name:"誤登録チーム",exact:true})).toHaveCount(0);
  expect((await request.get(`/api/v1/teams/${mistakenTeam.id}`)).status()).toBe(404);
  const team=await (await mutation(request,"/teams",{...teamInput,name:"削除操作検証チーム"})).json();

  await openClass("提出物・評価根拠");
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
  await page.getByLabel("資料名").fill("誤登録した提出物");
  await page.getByLabel("参照URL",{exact:true}).first().fill("https://example.com/deliverable");
  await page.getByRole("button",{name:"登録・更新"}).click();
  await expect(page.getByRole("button",{name:"誤登録した提出物を削除"})).toBeVisible();
  const [linked]=await (await request.get(`/api/v1/evidence?teamId=${team.id}`)).json();
  await mutation(request,`/evidence/${linked.id}`,undefined,"DELETE",409);
  await mutation(request,`/teams/${team.id}`,undefined,"DELETE",409);
  page.once("dialog",dialog=>dialog.accept());
  await page.getByRole("button",{name:"誤登録した提出物を削除"}).click();
  await expect(page.getByText("提出物がありません",{exact:true})).toBeVisible();
  expect(await (await request.get(`/api/v1/evidence?teamId=${team.id}`)).json()).toEqual([]);

  await page.getByLabel("評価証拠名").fill("誤登録した評価証拠");
  await page.getByLabel("確認内容").fill("削除の検証用");
  await page.getByRole("button",{name:"評価証拠を登録"}).click();
  page.once("dialog",dialog=>dialog.accept());
  await page.getByRole("button",{name:"誤登録した評価証拠を削除"}).click();
  await expect(page.getByText("評価証拠がありません",{exact:true})).toBeVisible();

  const repo=await (await mutation(request,"/repositories",{teamId:team.id,owner:"example",repository:"wrong-repo",ref:"main"})).json();
  await page.getByRole("button",{name:"GitHub・技術分析",exact:true}).click();
  page.once("dialog",dialog=>dialog.accept());
  await page.getByRole("button",{name:"登録を解除",exact:true}).click();
  await expect(page.getByText("リポジトリが登録されていません",{exact:true})).toBeVisible();
  expect((await request.get(`/api/v1/github/sync-status?repositoryId=${repo.id}`)).status()).toBe(404);

  await page.getByRole("button",{name:"設定・監査ログ",exact:true}).click();
  await page.getByLabel(className+"の最終審査を開始する").check();
  await page.getByRole("button",{name:"最終審査を開始",exact:true}).click();
  await expect(page.getByRole("status")).toHaveText("最終審査を開始しました。");
  const evidence=await (await mutation(request,"/evidence",{teamId:team.id,title:"採点に使う証拠",notes:"保護の検証"})).json();
  const classes=await (await request.get("/api/v1/classes")).json();
  const sessionId=classes.find((row:{id:number})=>row.id===school.id).session_id;
  await mutation(request,"/assessments/draft",{sessionId,teamId:team.id,revision:0,
    marks:[{studentKey:0,itemCode:"TEAM-01",grade:"A",evidenceId:evidence.id,comment:"検証"}]},"PUT");
  await mutation(request,`/evidence/${evidence.id}`,undefined,"DELETE",409);
  await mutation(request,`/teams/${team.id}`,undefined,"DELETE",409);
  const draft=await (await request.get(`/api/v1/assessments/teams/${team.id}?sessionId=${sessionId}`)).json();
  expect(draft.marks[0].evidenceId).toBe(evidence.id);
});
