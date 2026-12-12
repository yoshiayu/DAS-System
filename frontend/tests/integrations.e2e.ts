import { expect,test,type APIRequestContext } from "@playwright/test";
import { join } from "node:path";

async function requestJson<T>(request:APIRequestContext,path:string,method="GET",data?:unknown,expected=200):Promise<T> {
  const headers:Record<string,string>={};
  if (method!=="GET") {
    const csrf=await (await request.get("/api/v1/auth/csrf")).json() as {header:string;token:string};
    headers[csrf.header]=csrf.token;
  }
  const response=await request.fetch("/api/v1"+path,{method,data,headers});
  const body=await response.text();
  expect(response.status(),body).toBe(expected);
  return (body?JSON.parse(body):undefined) as T;
}

async function login(request:APIRequestContext,username:string,password:string) {
  const csrf=await (await request.get("/api/v1/auth/csrf")).json() as {header:string;token:string};
  const result=await request.post("/api/v1/auth/login",{form:{username,password},headers:{[csrf.header]:csrf.token},maxRedirects:0});
  expect(result.status()).toBe(204);
}

const password=process.env.DAS_TEST_ADMIN_PASSWORD;
const roles=["PL","TL","DL","DBL","QAL"];
const contextOptions={baseURL:process.env.DAS_TEST_FRONTEND??"http://127.0.0.1:3000"};

async function fixture(req:APIRequestContext,baselineRef:string|null){
  await login(req,process.env.DAS_TEST_ADMIN_USER??"admin",password!);
  const unique=Date.now().toString()+Math.random().toString(36).slice(2,6);
  const school=await requestJson<{id:number}>(req,"/classes","POST",{academicYear:2026,semester:"後期",name:"連携試験 "+unique});
  const schoolRows=await requestJson<{id:number;session_id:number;rubric_id:string}[]>(req,"/classes");
  const session=schoolRows.find(row=>row.id===school.id)!;
  const student=await requestJson<{id:number}>(req,"/students","POST",{classId:school.id,studentNumber:"S-001",name:"合成 学生"});
  const team=await requestJson<{id:number}>(req,"/teams","POST",{classId:school.id,name:"連携確認",projectName:"練習用",
    format:1,baselineRef,members:[{studentId:student.id,roles}]});
  await requestJson(req,`/evaluation-sessions/${session.session_id}/phase`,"PUT");
  return {unique,school,session,student,team};
}

async function finished<T extends {status:string;error?:string}>(req:APIRequestContext,path:string) {
  let result:T|undefined;
  await expect.poll(async()=>{
    result=await requestJson<T>(req,path);
    return result.status;
  },{timeout:150_000,intervals:[1000,1500,2000]}).toMatch(/SUCCEEDED|FAILED/);
  expect(result!.status,result!.error).toBe("SUCCEEDED");
  return result!;
}

test("講師・閲覧権限と提出物・チェックリスト",async ({page,browser})=>{
  test.skip(!password,"一時環境の管理者パスワードが必要です");
  const admin=page.request;
  const {unique,school,session,team}=await fixture(admin,null);
  const instructor="qa.instructor."+unique, viewer="qa.viewer."+unique;
  await requestJson(admin,"/accounts","POST",{username:instructor,password,role:"INSTRUCTOR",classIds:[school.id]});
  await requestJson(admin,"/accounts","POST",{username:viewer,password,role:"VIEWER",classIds:[]});
  const teacher=await browser.newContext(contextOptions), restricted=await browser.newContext(contextOptions);
  try {
    await login(teacher.request,instructor,password!);
    await login(restricted.request,viewer,password!);
    const req=teacher.request;
    expect((await requestJson<{roles:string[]}>(req,"/auth/me")).roles).toContain("INSTRUCTOR");
    await requestJson(restricted.request,`/teams/${team.id}/members`,"GET",undefined,403);

    const checksPath=`/deliverable-checks?teamId=${team.id}&rubricId=${session.rubric_id}`;
    type ChecklistRow={code:string;category:string;due_date:string;status:string;overdue:boolean};
    const empty=await requestJson<ChecklistRow[]>(req,checksPath);
    expect(empty).toHaveLength(61);
    const today=new Intl.DateTimeFormat("sv-SE",{timeZone:"Asia/Tokyo",year:"numeric",month:"2-digit",day:"2-digit"}).format(new Date());
    expect(empty.every(row=>row.overdue===(row.due_date<today))).toBe(true);
    const prototypeRows=empty.filter(row=>row.category==="PROTOTYPE");
    await page.goto("/documents");
    await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
    await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
    const checklist=page.locator("section").filter({has:page.getByRole("heading",{name:"提出物チェックリスト",exact:true})});
    await checklist.getByRole("button",{name:"プロトタイプ",exact:true}).click();
    await expect(checklist.getByRole("row")).toHaveCount(prototypeRows.length+1);
    await expect(checklist.getByText("期限超過",{exact:true})).toHaveCount(prototypeRows.filter(row=>row.overdue).length);

    const csrf=await (await req.get("/api/v1/auth/csrf")).json() as {header:string;token:string};
    const text="開発目的\n機能要件\n非機能要件\n";
    const onTime=await req.post("/api/v1/deliverables",{headers:{[csrf.header]:csrf.token},multipart:{
      teamId:String(team.id),category:"REQUIREMENTS",title:"期限内の要件定義書",submittedAt:"2026-12-22T14:59:59Z",
      file:{name:"requirements.txt",mimeType:"text/plain",buffer:Buffer.from(text)},
    }});
    expect(onTime.status(),await onTime.text()).toBe(200);
    const submittedOnTime=await requestJson<ChecklistRow[]>(req,checksPath);
    expect(submittedOnTime.filter(row=>row.category==="REQUIREMENTS").every(row=>row.overdue===false)).toBe(true);
    const uploaded=await req.post("/api/v1/deliverables",{headers:{[csrf.header]:csrf.token},multipart:{
      teamId:String(team.id),category:"REQUIREMENTS",title:"検証用要件定義書",submittedAt:"2026-12-22T15:00:00Z",
      file:{name:"requirements.txt",mimeType:"text/plain",buffer:Buffer.from(text)},
    }});
    expect(uploaded.status(),await uploaded.text()).toBe(200);
    const file=await uploaded.json() as {id:number};
    const content=await requestJson<{document:{status:string;text:string};matches:{name:string}[]}>(req,
      `/deliverables/${file.id}/content-review?rubricId=${session.rubric_id}`);
    expect(content.document.status).toBe("EXTRACTED");
    expect(content.document.text).toContain("非機能要件");
    expect(content.matches.map(row=>row.name)).toContain("機能要件");
    expect(await (await req.get(`/api/v1/deliverables/${file.id}/download`)).text()).toBe(text);
    const checks=await requestJson<ChecklistRow[]>(req,checksPath);
    expect(checks).toHaveLength(61);
    const check=checks.find(row=>row.category==="REQUIREMENTS")!;
    expect(check.overdue).toBe(true);
    await requestJson(req,`/deliverable-checks/${check.code}`,"PUT",{teamId:team.id,rubricId:session.rubric_id,status:"VERIFIED",note:"原本を照合"});
    const reviewed=await requestJson<{code:string;status:string}[]>(req,checksPath);
    expect(reviewed.find(row=>row.code===check.code)?.status).toBe("VERIFIED");
  } finally {
    await teacher.close();
    await restricted.close();
  }
});

test("YEASの全項目、評価証拠なしの採点、提出物の証拠化と一括確認",async ({page})=>{
  test.skip(!password,"一時環境の管理者パスワードが必要です");
  test.setTimeout(45_000);
  const req=page.request;
  const {school,session,team}=await fixture(req,null);
  const yes=await requestJson<{version:string;published:boolean;criteria:Record<string,{grades:Record<string,string>}>}>(
    req,`/yeas/catalog?classId=${school.id}`);
  expect(yes.version).toBe("YEAS-v1.0-draft.1");
  expect(yes.published).toBe(false);
  expect(Object.keys(yes.criteria)).toHaveLength(107);
  expect(Object.keys(yes.criteria["TEAM-01"].grades)).toHaveLength(6);
  expect(await requestJson(req,`/evidence?teamId=${team.id}`)).toEqual([]);

  await page.goto("/evaluation");
  await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
  await expect(page.getByText(/YEAS-v1.0-draft.1（暫定版）/)).toBeVisible();
  const row=page.getByRole("row").filter({has:page.getByLabel("要件定義の評価",{exact:true})});
  await row.getByText("評価基準と段階別の判定条件").click();
  await expect(row.getByText("確認ポイント")).toBeVisible();
  await page.getByLabel("要件定義の評価",{exact:true}).selectOption("A");
  await page.getByLabel("要件定義の判断理由").fill("講師が代表シナリオを直接確認");
  await page.getByRole("button",{name:"下書きを保存"}).click();
  await expect(page.getByRole("status")).toHaveText("評価の下書きを保存しました。");
  const draft=await requestJson<{marks:{itemCode:string;evidenceId:number|null;points:number}[]}>(req,
    `/assessments/teams/${team.id}?sessionId=${session.session_id}`);
  expect(draft.marks[0]).toMatchObject({itemCode:"TEAM-01",evidenceId:null,points:4});

  const csrf=await (await req.get("/api/v1/auth/csrf")).json() as {header:string;token:string};
  const material=await req.post("/api/v1/deliverables",{headers:{[csrf.header]:csrf.token},multipart:{
    teamId:String(team.id),category:"REQUIREMENTS",title:"提出した要件",sourceUrl:"https://example.invalid/requirements",
  }});
  expect(material.status()).toBe(200);
  const saved=await material.json() as {id:number};
  const evidence=await requestJson<{id:number;title:string;deliverable_id:number}[]>(req,`/evidence?teamId=${team.id}`);
  expect(evidence).toMatchObject([{title:"提出した要件",deliverable_id:saved.id}]);

  await page.getByRole("button",{name:"提出物・評価根拠",exact:true}).click();
  const checklist=page.locator("section").filter({has:page.getByRole("heading",{name:"提出物チェックリスト",exact:true})});
  const first=checklist.getByRole("row").filter({has:page.getByLabel("アプリケーション名の確認状態")});
  await first.getByText("提出物の確認基準").click();
  await expect(first.getByText("合格基準",{exact:true})).toBeVisible();
  await expect(first).toContainText("2026/12/22 23:59");
  await checklist.getByLabel("アプリケーション名の確認状態").selectOption("VERIFIED");
  await checklist.getByLabel("チーム情報の確認状態").selectOption("SUBMITTED");
  await checklist.getByRole("button",{name:"一括保存（2件）"}).click();
  await expect(page.getByRole("status")).toHaveText("提出物のチェックを一括保存しました。");
  const checks=await requestJson<{code:string;status:string}[]>(req,`/deliverable-checks?teamId=${team.id}&rubricId=${session.rubric_id}`);
  expect(checks.find(row=>row.code==="REQUIREMENTS-01")?.status).toBe("VERIFIED");
  expect(checks.find(row=>row.code==="REQUIREMENTS-02")?.status).toBe("SUBMITTED");
});

test("CSVのプレビュー・更新と2〜5名チームの役職兼務・採点",async ({page})=>{
  test.skip(!password,"一時環境の管理者パスワードが必要です");
  const req=page.request;
  const {school,session,student}=await fixture(req,null);
  await page.goto("/students");
  await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
  const {readFile}=await import("node:fs/promises");
  const [excelTemplate]=await Promise.all([page.waitForEvent("download"),
    page.getByRole("link",{name:"Excelテンプレートをダウンロード",exact:true}).click()]);
  const [csvTemplate]=await Promise.all([page.waitForEvent("download"),
    page.getByRole("link",{name:"CSVテンプレートをダウンロード",exact:true}).click()]);
  expect(excelTemplate.suggestedFilename()).toBe("das-students-template.xlsx");
  expect(csvTemplate.suggestedFilename()).toBe("das-students-template.csv");
  const csrf=await (await req.get("/api/v1/auth/csrf")).json() as {header:string;token:string};
  const excelPreview=await req.post("/api/v1/students/import/excel-preview",{headers:{[csrf.header]:csrf.token},multipart:{
    classId:String(school.id),
    file:{name:excelTemplate.suggestedFilename(),mimeType:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      buffer:await readFile((await excelTemplate.path())!)},
  }});
  expect(excelPreview.status()).toBe(400);
  expect((await excelPreview.json()).detail).toBe("Excelに読み込めるデータ行がありません。");
  const csvHeader=await readFile((await csvTemplate.path())!);
  expect(csvHeader.toString("utf8")).toBe("\ufeff学籍番号,氏名,GitHubユーザー名,学年,GitHubユーザーID,Commitメールアドレス,担当機能,備考\r\n");
  const csv=await req.post("/api/v1/students/import/csv-preview",{headers:{[csrf.header]:csrf.token},multipart:{
    classId:String(school.id),mode:"UPDATE_ONLY",
    file:{name:csvTemplate.suggestedFilename(),mimeType:"text/csv",buffer:Buffer.concat([csvHeader,Buffer.from("S-001,更新済み 学生,,2,,,連携担当,\r\n")])},
  }});
  expect(csv.status(),await csv.text()).toBe(200);
  const csvPreview=await csv.json();
  expect(csvPreview.counts).toMatchObject({updated:1,errors:0});
  expect((await applyRoster(req,csvPreview)).applied).toBe(true);
  const update=await requestJson<{name:string;yearLevel:number;responsibility:string}>(req,`/students/${student.id}`);
  expect(update).toMatchObject({name:"更新済み 学生",yearLevel:2,responsibility:"連携担当"});
  for (const size of [2,3,4,5]) {
    const ids:number[]=[];
    for (let i=0;i<size;i++) {
      const entry=await requestJson<{id:number}>(req,"/students","POST",{classId:school.id,studentNumber:`S-${size}-${i}`,name:`学生 ${size}-${i}`});
      ids.push(entry.id);
    }
    const name=`${size}名チーム`;
    const assignments=ids.map((studentId,i)=>({studentId,roles:roles.filter((_,roleIndex)=>roleIndex%size===i)}));
    if (size<=3) {
      await page.goto("/teams");
      await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
      await page.getByLabel("チーム名").fill(name);
      await page.getByLabel("アプリケーション名").fill("編成の確認");
      await page.getByLabel("開発形式").selectOption(String(size));
      for (const [index,role] of roles.entries()) {
        await page.getByLabel(new RegExp("^"+role+" ·")).selectOption(String(ids[index%size]));
      }
      await page.getByRole("button",{name:"登録",exact:true}).click();
      await expect(page.getByRole("cell",{name,exact:true})).toBeVisible();
    } else {
      await requestJson(req,"/teams","POST",{classId:school.id,name,projectName:"編成の確認",format:size,
        developmentTheme:"検索機能",startDate:"2026-09-01",endDate:"2027-01-30",difficulty:"INTERMEDIATE",members:assignments});
    }
    const teams=await requestJson<{id:number;name:string}[]>(req,`/classes/${school.id}/teams`);
    const team=teams.find(row=>row.name===name)!;
    const members=await requestJson<{id:number;roles:string}[]>(req,`/teams/${team.id}/members`);
    expect(members).toHaveLength(size);
    expect(members.flatMap(member=>member.roles.split(",")).sort()).toEqual([...roles].sort());
    expect(members.filter(member=>member.roles.includes(",")).length).toBe(Math.min(size,5-size));
    if (size===2) {
      const evidence=await requestJson<{id:number}>(req,"/evidence","POST",{teamId:team.id,title:"兼務評価",notes:"テスト根拠"});
      const target={sessionId:session.session_id,teamId:team.id};
      const draft=await requestJson<{revision:number;items:{code:string;category:string}[]}>(req,
        `/assessments/teams/${team.id}?sessionId=${target.sessionId}`);
      const marks=draft.items.flatMap(item=>{
        const subjects=item.category==="TEAM"?[0]:item.category==="INDIVIDUAL"?ids:
          assignments.filter(member=>member.roles.includes(item.category)).map(member=>member.studentId);
        return subjects.map(studentKey=>({studentKey,itemCode:item.code,grade:item.category==="DL"?"A":"S",
          evidenceId:evidence.id,comment:"兼務の評価"}));
      });
      await requestJson(req,"/assessments/draft","PUT",{...target,revision:draft.revision,marks});
      const result=await requestJson<{finalized:boolean;result:{summary:{maximum:number;average:number;rank:string};
        individuals:{studentId:number;rolePoints:number;total:number}[]}}>(req,"/assessments/finalize","POST",{...target,revision:draft.revision+1});
      expect(result.finalized).toBe(true);
      expect(result.result.summary).toMatchObject({maximum:200,average:98.67,rank:"S"});
      const concurrent=result.result.individuals.find(person=>person.studentId===ids[0])!;
      expect(concurrent.rolePoints).toBeCloseTo(112/3,8);
      expect(concurrent.total).toBeCloseTo(60+112/3,8);
      const report=await req.get(`/api/v1/reports/download?classId=${school.id}&sessionId=${target.sessionId}&teamId=${team.id}&format=pdf`);
      expect(report.status()).toBe(200);
      const pdf=await report.body();
      expect(pdf.subarray(0,5).toString()).toBe("%PDF-");
      if (process.env.DAS_TEST_ARTIFACTS) {
        const {writeFile}=await import("node:fs/promises");
        await writeFile(join(process.env.DAS_TEST_ARTIFACTS,"concurrent-role-team.pdf"),pdf);
      }
    }
  }
  const leaders=await requestJson<{team_name:string}[]>(req,`/roles/PL/members?classId=${school.id}`);
  expect(leaders.map(row=>row.team_name)).toContain("4名チーム");
  expect(leaders.map(row=>row.team_name)).toContain("5名チーム");
});

type RosterPreview={classId:number;mode:string;revision:string;rows:{source:unknown}[];counts:{errors:number}};
type RosterResult={applied:boolean;counts:Record<string,number>;preview:RosterPreview|null};

function applyRoster(req:APIRequestContext,preview:RosterPreview) {
  return requestJson<RosterResult>(req,"/students/import","POST",{
    classId:preview.classId,mode:preview.mode,rows:preview.rows.map(row=>row.source),revision:preview.revision,
  });
}

async function previewCsv(req:APIRequestContext,classId:number,contents:string,mode="UPSERT") {
  const csrf=await (await req.get("/api/v1/auth/csrf")).json() as {header:string;token:string};
  const response=await req.post("/api/v1/students/import/csv-preview",{headers:{[csrf.header]:csrf.token},multipart:{
    classId:String(classId),mode,file:{name:"roster.csv",mimeType:"text/csv",buffer:Buffer.from(contents)},
  }});
  expect(response.status(),await response.text()).toBe(200);
  return await response.json() as RosterPreview;
}

test("Excel再取込で学生ID・所属・役職・評価を維持し、CSVで部分更新する",async ({page})=>{
  test.skip(!password,"一時環境の管理者パスワードが必要です");
  const req=page.request;
  await login(req,process.env.DAS_TEST_ADMIN_USER??"admin",password!);
  const className="名簿UPSERT "+Date.now();
  const school=await requestJson<{id:number}>(req,"/classes","POST",{academicYear:2026,semester:"後期",name:className});
  const session=(await requestJson<{id:number;session_id:number}[]>(req,"/classes")).find(row=>row.id===school.id)!;
  await page.goto("/students");
  await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
  const mode=page.getByLabel("インポートモード");
  await expect(mode).toHaveValue("UPSERT");
  await expect(page.getByLabel("表示件数").getByRole("option")).toHaveText(["10件","25件","50件","100件"]);
  await page.getByLabel("表示件数").selectOption("25");
  await expect(page.getByLabel("表示件数")).toHaveValue("25");
  const file=page.getByLabel("学生名簿のExcelファイル");
  const preview=page.getByRole("region",{name:"インポート前プレビュー"});
  const result=page.getByRole("region",{name:"インポート実行結果"});
  const registered=()=>requestJson<{id:number;studentNumber:string;name:string;githubLogin:string|null;yearLevel:number|null;githubUserId:number|null;commitEmail:string|null;responsibility:string|null}[]>(
    req,`/students?classId=${school.id}`);
  await file.setInputFiles(join(__dirname,"fixtures/roster-initial.xlsx"));
  await page.getByRole("button",{name:"Excelを読み込む"}).click();
  await expect(preview.getByText("1件の登録プレビュー")).toBeVisible();
  await page.getByRole("button",{name:"一括登録・更新"}).click();
  await expect(result.getByText("インポート実行結果")).toBeVisible();
  const [student]=await registered();
  expect(student).toMatchObject({studentNumber:"001",name:"初回 学生",githubLogin:null});
  const team=await requestJson<{id:number}>(req,"/teams","POST",{classId:school.id,name:"名簿検証",projectName:"評価を保持",
    format:1,members:[{studentId:student.id,roles}]});
  const evidence=await requestJson<{id:number}>(req,"/evidence","POST",{teamId:team.id,title:"名簿試験根拠",notes:"テストデータ"});
  await requestJson(req,`/evaluation-sessions/${session.session_id}/phase`,"PUT");
  const assessmentPath=`/assessments/teams/${team.id}?sessionId=${session.session_id}`;
  const draft=await requestJson<{revision:number}>(req,assessmentPath);
  const evaluated=await requestJson<{marks:unknown[]}>(req,"/assessments/draft","PUT",{teamId:team.id,sessionId:session.session_id,revision:draft.revision,
    marks:[{studentKey:student.id,itemCode:"TL-01",grade:"A",evidenceId:evidence.id,comment:"検証した"}]});
  const updateFile=join(__dirname,"fixtures/roster-update.xlsx");
  await file.setInputFiles(updateFile);
  await page.getByRole("button",{name:"Excelを読み込む"}).click();
  await expect(preview.getByRole("cell",{name:"example-001",exact:true})).toBeVisible();
  await expect(preview.getByRole("cell",{name:"新規登録",exact:true})).toBeVisible();
  await page.getByRole("button",{name:"一括登録・更新"}).click();
  await expect(result.getByText("更新",{exact:true})).toBeVisible();
  const updated=await registered();
  expect(updated).toHaveLength(2);
  expect(updated.find(row=>row.studentNumber==="001")).toMatchObject({id:student.id,name:"初回 学生",githubLogin:"example-001",yearLevel:2,
    githubUserId:10101,commitEmail:"roster001@example.invalid",responsibility:"画面実装"});
  expect(await requestJson(req,`/teams/${team.id}/members`)).toMatchObject([{id:student.id,roles:"DBL,DL,PL,QAL,TL"}]);
  expect((await requestJson<{marks:unknown[]}>(req,assessmentPath)).marks).toEqual(evaluated.marks);

  await file.setInputFiles(updateFile);
  await page.getByRole("button",{name:"Excelを読み込む"}).click();
  await expect(preview.getByRole("cell",{name:"変更なし",exact:true})).toHaveCount(2);
  await page.getByRole("button",{name:"一括登録・更新"}).click();
  await expect(result.getByText("2件",{exact:true})).toHaveCount(2);
  expect(await registered()).toEqual(updated);

  const csv=await previewCsv(req,school.id,"学籍番号,氏名,GitHubユーザー名,学年,備考\r\n001,氏名 修正,changed-001,,更新済み\r\n","UPDATE_ONLY");
  expect((await applyRoster(req,csv)).counts).toMatchObject({updated:1,inserted:0});
  expect((await registered()).find(row=>row.id===student.id)).toMatchObject({name:"氏名 修正",githubLogin:"changed-001",yearLevel:2,
    githubUserId:10101,commitEmail:"roster001@example.invalid",responsibility:"画面実装",notes:"更新済み"});

  await mode.selectOption("INSERT_ONLY");
  const invalidFile=Buffer.from("学籍番号,氏名,GitHubユーザー名\r\n001,氏名 修正,\r\n003,新規,@bad\r\n,欠番,\r\n004,別学生,CHANGED-001\r\n");
  await page.getByLabel("学生名簿のCSVファイル").setInputFiles({name:"invalid.csv",mimeType:"text/csv",buffer:invalidFile});
  await page.getByRole("button",{name:"CSVを読み込む"}).click();
  await expect(preview.getByText("このクラスに登録済みです。",{exact:true})).toBeVisible();
  await expect(preview.getByRole("row").filter({hasText:"GitHubユーザー名の形式が不正"})).toContainText("3行目");
  await expect(preview.getByRole("row").filter({hasText:"学籍番号が未入力"})).toContainText("4行目");
  await expect(preview.getByRole("row").filter({hasText:"学籍番号 001（氏名 修正）に登録済み"})).toContainText("5行目");
  await expect(page.getByRole("button",{name:"一括登録・更新"})).toBeDisabled();
  const unknown=await previewCsv(req,school.id,"学籍番号,氏名\n055,未登録\n","UPDATE_ONLY");
  expect(unknown.counts.errors).toBe(1);
  expect((await applyRoster(req,unknown)).applied).toBe(false);

  const pending=await previewCsv(req,school.id,"学籍番号,氏名\n001,更新候補\n007,別の新規学生\n");
  await requestJson(req,"/students/"+student.id,"PUT",{...(await registered()).find(row=>row.id===student.id),classId:school.id,name:"同時編集"});
  const stale=await applyRoster(req,pending);
  expect(stale).toMatchObject({applied:false,counts:{inserted:0,updated:0,skipped:2}});
  expect((await registered()).map(row=>row.studentNumber)).toEqual(["001","002"]);

  const destination=await requestJson<{id:number}>(req,"/classes","POST",{academicYear:2026,semester:"後期",name:className+"移動先"});
  const unassigned=updated.find(row=>row.studentNumber==="002")!;
  await requestJson(req,`/students/${student.id}/class`,"PUT",{classId:destination.id},409);
  const moved=await requestJson<{id:number;classId:number}>(req,`/students/${unassigned.id}/class`,"PUT",{classId:destination.id});
  expect(moved).toMatchObject({id:unassigned.id,classId:destination.id});
  expect((await registered()).map(row=>row.id)).toEqual([student.id]);
});

test("ローカルOllamaで候補生成と講師判断を保存",async ({page})=>{
  test.skip(!password||process.env.DAS_TEST_LIVE!=="1","ローカルOllamaの検証環境が必要です");
  test.setTimeout(180_000);
  const req=page.request;
  const {session,team}=await fixture(req,null);
  const evidence=await requestJson<{id:number}>(req,"/evidence","POST",{teamId:team.id,title:"合成の観察記録",
    notes:"架空のシステムで要件を確認した。機能要件にユーザー登録と一覧検索が明記されている。非機能要件に応答2秒以内と同時利用10人が明記されている。"});
  const ai=await requestJson<{id:number}>(req,"/ai/analyze","POST",{teamId:team.id,sessionId:session.session_id,
    studentKey:0,itemCode:"TEAM-01",evidenceIds:[evidence.id],externalApproved:false});
  const aiResult=await finished<{status:string;error:string;result_id:number;suggestion:{reason:string;evidenceIds:number[]}}>(req,`/ai/jobs/${ai.id}`);
  expect(aiResult.suggestion.reason).not.toBe("");
  expect(aiResult.suggestion.evidenceIds).toEqual([evidence.id]);
  await requestJson(req,`/ai/results/${aiResult.result_id}/review`,"POST",{decision:"REFERENCED",reason:"合成の根拠と照合した。"});
  const resultRows=await requestJson<{id:number;decision:string}[]>(req,`/ai/results?teamId=${team.id}&sessionId=${session.session_id}`);
  expect(resultRows.find(row=>row.id===aiResult.result_id)?.decision).toBe("REFERENCED");
  const before=await requestJson<{marks:unknown[]}>(req,`/assessments/teams/${team.id}?sessionId=${session.session_id}`);
  expect(before.marks).toHaveLength(0);
});

test("公開GitHubのIssue・コミット・PR・ブランチを同期",async ({page})=>{
  test.skip(!password||process.env.DAS_TEST_GITHUB_LIVE!=="1","公開GitHubの実接続検証が指定されていません");
  test.setTimeout(240_000);
  const req=page.request;
  const {team}=await fixture(req,null);
  const repo=await requestJson<{id:number}>(req,"/repositories","POST",
    {teamId:team.id,owner:"spring-guides",repository:"gs-rest-service",ref:"main"});
  const gitJob=await requestJson<{id:number}>(req,`/repositories/${repo.id}/sync`,"POST",{});
  const activity=await finished<{status:string;error:string;result:{issues:unknown[];commits:unknown[];pullRequests:unknown[];reviews:unknown[];branches:unknown[]}}>(req,`/analysis/jobs/${gitJob.id}`);
  expect(activity.result.issues.length).toBeGreaterThan(0);
  expect(activity.result.commits.length).toBeGreaterThan(0);
  expect(activity.result.pullRequests.length).toBeGreaterThan(0);
  expect(activity.result.branches.length).toBeGreaterThan(0);
  console.log(`GitHub 実データ Issues=${activity.result.issues.length} Commits=${activity.result.commits.length} PRs=${activity.result.pullRequests.length} Reviews=${activity.result.reviews.length} Branches=${activity.result.branches.length}`);
});

test("公開GitHubのZIPで差分・言語・技術を比較",async ({page})=>{
  test.skip(!password||process.env.DAS_TEST_ARCHIVE_LIVE!=="1","公開ソースアーカイブの検証が指定されていません");
  test.setTimeout(180_000);
  const req=page.request;
  const baselineRef=process.env.DAS_TEST_GITHUB_BASELINE??null;
  const {team,school}=await fixture(req,baselineRef);
  const repo=await requestJson<{id:number}>(req,"/repositories","POST",
    {teamId:team.id,owner:"spring-guides",repository:"gs-rest-service",ref:"main"});
  const sourceJob=await requestJson<{id:number}>(req,"/analysis/jobs","POST",{repositoryId:repo.id});
  const source=await finished<{status:string;error:string;result:{languages:Record<string,{codeLines:number}>;technologies:Record<string,string[]>;
    changes:unknown[];baselineSha:string;downloadMethod:string;javaQuality:NonNullable<import("../app/api").SourceResult["javaQuality"]>}}>(req,`/analysis/jobs/${sourceJob.id}`);
  expect(source.result.languages.Java.codeLines).toBeGreaterThan(0);
  expect(source.result.technologies["Spring Boot"].length).toBeGreaterThan(0);
  expect(source.result.changes.length).toBeGreaterThan(0);
  expect(source.result.downloadMethod).toBe("PUBLIC_ZIP");
  expect(source.result.javaQuality.selectedFiles).toBeGreaterThan(0);
  expect(source.result.javaQuality.engines["PMD"].unavailable).toBe(false);
  expect(source.result.javaQuality.engines["Checkstyle"].unavailable).toBe(false);
  if (baselineRef) expect(source.result.baselineSha).toBe(baselineRef);
  console.log(`GitHub 公式ZIP 差分 ${source.result.changes.length} 件、Java ${source.result.languages.Java.codeLines} 行`);
  await page.goto("/analysis");
  await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
  await expect(page.getByRole("img",{name:"チーム別技術ヒートマップ"}).locator("svg")).toBeVisible();
  await expect(page.getByRole("img",{name:"チーム別言語使用量"}).locator("svg")).toBeVisible();
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
  await page.getByRole("button",{name:"ソース・言語・技術",exact:true}).click();
  await expect(page.getByRole("img",{name:"言語別コード行数"}).locator("svg")).toBeVisible();
  await expect(page.getByText(/^PMD · 処理済み/)).toBeVisible();
  await expect(page.getByText(/^Checkstyle · 処理済み/)).toBeVisible();
});

test("公開Pull Requestの承認レビューを実データから取得",async ({page})=>{
  test.skip(!password||process.env.DAS_TEST_REVIEW_LIVE!=="1","公開GitHubレビューの検証が指定されていません");
  const req=page.request;
  const {team}=await fixture(req,null);
  const repo=await requestJson<{id:number}>(req,"/repositories","POST",
    {teamId:team.id,owner:"microsoft",repository:"vscode-jupyter-keymap",ref:"main"});
  const review=await requestJson<{pullRequest:number;reviews:{state:string;author:string}[]}>(req,
    `/repositories/${repo.id}/pull-requests/10/reviews`);
  expect(review.pullRequest).toBe(10);
  expect(review.reviews.some(row=>row.state==="APPROVED" && !!row.author)).toBe(true);
  console.log(`GitHub PR #10 実レビュー ${review.reviews.length} 件、承認あり`);
});

test("公開GitHubを初回取得して差分同期する",async ({page})=>{
  test.skip(!password||process.env.DAS_TEST_DELTA_LIVE!=="1","公開リポジトリの差分同期が指定されていません");
  test.setTimeout(240_000);
  const req=page.request;
  const {team,school}=await fixture(req,null);
  const repo=await requestJson<{id:number}>(req,"/repositories","POST",
    {teamId:team.id,owner:"microsoft",repository:"vscode-jupyter-keymap",ref:"main"});
  type Snapshot={status:string;result:{syncMode:string;commitSyncMode:string;commits:{sha:string}[];issues:{number:number}[]}};
  const initialJob=await requestJson<{id:number}>(req,`/repositories/${repo.id}/sync`,"POST",{full:true});
  const initial=await finished<Snapshot>(req,`/analysis/jobs/${initialJob.id}`);
  expect(initial.result.syncMode).toBe("FULL");
  expect(initial.result.commits.length).toBeGreaterThan(0);
  const deltaJob=await requestJson<{id:number}>(req,`/repositories/${repo.id}/sync`,"POST",{});
  const delta=await finished<Snapshot>(req,`/analysis/jobs/${deltaJob.id}`);
  expect(delta.result.syncMode).toBe("INCREMENTAL");
  expect(delta.result.commitSyncMode).toBe("INCREMENTAL");
  expect(delta.result.commits.map(commit=>commit.sha)).toEqual(initial.result.commits.map(commit=>commit.sha));
  expect(delta.result.issues.map(issue=>issue.number).sort()).toEqual(initial.result.issues.map(issue=>issue.number).sort());
  await page.goto("/analysis");
  await page.getByLabel("クラス",{exact:true}).selectOption(String(school.id));
  await page.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
  await expect(page.getByRole("button",{name:"全期間を再取得",exact:true})).toBeVisible();
  await page.getByRole("button",{name:"GitHub活動",exact:true}).click();
  await expect(page.getByText("差分同期後の全期間集計",{exact:false})).toBeVisible();
  console.log(`GitHub 実差分同期 Issues=${delta.result.issues.length} Commits=${delta.result.commits.length}`);
});

test("管理画面から講師を発行し、クラス・アカウント・監査ログを管理できる",async ({page,browser})=>{
  test.skip(!password,"一時環境の管理者パスワードが必要です");
  const admin=page.request;
  await login(admin,process.env.DAS_TEST_ADMIN_USER??"admin",password!);
  const suffix=Date.now().toString();
  const className="講師担当 "+suffix;
  const otherName="別クラス "+suffix;
  const instructor="teacher."+suffix;
  const renamed=instructor+".updated";
  const initialPassword="Teacher-first-pass-456";
  const updatedPassword="Teacher-new-pass-456";
  const school=await requestJson<{id:number}>(admin,"/classes","POST",{academicYear:2026,semester:"後期",name:className});
  const other=await requestJson<{id:number}>(admin,"/classes","POST",{academicYear:2026,semester:"後期",name:otherName});
  const sessions=await requestJson<{id:number;session_id:number}[]>(admin,"/classes");
  const session=sessions.find(row=>row.id===school.id)!;
  const otherSession=sessions.find(row=>row.id===other.id)!;
  const student=await requestJson<{id:number}>(admin,"/students","POST",{classId:school.id,studentNumber:"001",name:"講師管理テスト"});
  const team=await requestJson<{id:number}>(admin,"/teams","POST",{classId:school.id,name:"講師採点チーム",projectName:"検証",format:1,
    members:[{studentId:student.id,roles}]});
  await requestJson(admin,"/accounts","POST",{username:instructor,password:initialPassword,role:"INSTRUCTOR",classIds:[]},400);
  await page.goto("/settings");
  await page.getByLabel("ユーザー名",{exact:true}).fill(instructor);
  await page.getByLabel("初期パスワード").fill(initialPassword);
  await page.getByLabel(`2026年度 後期 · ${className}`,{exact:true}).check();
  await page.getByRole("button",{name:"発行",exact:true}).click();
  await expect(page.getByRole("status")).toHaveText("アカウントを発行しました。");

  const teacher=await browser.newContext(contextOptions);
  try {
    const view=await teacher.newPage();
    await view.goto("/settings");
    await view.getByLabel("ユーザー名").fill(instructor);
    await view.getByLabel("パスワード").fill(initialPassword);
    await view.getByRole("button",{name:"ログイン",exact:true}).click();
    await expect(view.getByRole("heading",{name:"最終審査の開始"})).toBeVisible();
    await expect(view.getByRole("heading",{name:"アカウント管理"})).toHaveCount(0);
    expect((await requestJson<{id:number}[]>(teacher.request,"/classes")).map(row=>row.id)).toEqual([school.id]);
    await requestJson(teacher.request,`/evaluation-sessions/${otherSession.session_id}/phase`,"PUT",{},403);
    await view.getByLabel(className+"の最終審査を開始する").check();
    await view.getByRole("button",{name:"最終審査を開始",exact:true}).click();
    await expect(view.getByText("最終審査中",{exact:true})).toBeVisible();

    await view.getByRole("button",{name:"評価入力",exact:true}).click();
    await view.getByRole("combobox",{name:"チーム",exact:true}).selectOption(String(team.id));
    await view.getByLabel("要件定義の評価",{exact:true}).selectOption("A");
    await view.getByLabel("要件定義の判断理由",{exact:true}).fill("担当講師が確認しました。");
    await view.getByRole("button",{name:"下書きを保存"}).click();
    await expect(view.getByRole("status")).toHaveText("評価の下書きを保存しました。");
    await requestJson(teacher.request,"/accounts","GET",undefined,403);

    await page.getByRole("button",{name:className+"を編集",exact:true}).click();
    await page.getByLabel("クラス名").fill(className+" 修正");
    await page.getByRole("button",{name:"クラスの変更を保存"}).click();
    await expect(page.getByRole("status")).toHaveText("クラスを更新しました。");
    page.once("dialog",dialog=>dialog.accept());
    await page.getByRole("button",{name:className+" 修正を削除",exact:true}).click();
    await expect(page.getByRole("status")).toHaveText("クラスを削除しました。");
    expect(await requestJson(teacher.request,"/classes")).toEqual([]);
    await requestJson(teacher.request,`/students/${student.id}`,"GET",undefined,404);
    await page.getByRole("button",{name:className+" 修正を復元",exact:true}).click();
    await expect(page.getByRole("status")).toHaveText("クラスを復元しました。");
    expect(await requestJson<{id:number}>(teacher.request,`/students/${student.id}`)).toMatchObject({id:student.id});

    type AuditRow={id:number;action:string;subject:string;deletable:boolean};
    const audit=await requestJson<AuditRow[]>(admin,`/audit-logs?classId=${school.id}`);
    const log=audit.find(row=>row.action==="CLASS_UPDATED")!;
    const older=await requestJson<AuditRow[]>(admin,`/audit-logs?classId=${school.id}&before=${log.id}`);
    expect(older.length).toBeGreaterThan(0);
    expect(older.every(row=>row.id<log.id)).toBe(true);
    await requestJson(teacher.request,`/audit-logs/${log.id}`,"DELETE",undefined,403);
    await page.getByLabel("監査ログの表示範囲").selectOption(String(school.id));
    page.once("dialog",dialog=>dialog.accept());
    await page.getByRole("button",{name:`監査ログ ${log.id} を削除`,exact:true}).click();
    await expect(page.getByRole("status")).toHaveText("監査ログを削除しました。");
    const after=await requestJson<AuditRow[]>(admin,`/audit-logs?classId=${school.id}`);
    expect(after.some(row=>row.id===log.id)).toBe(false);
    const deletion=after.find(row=>row.action==="AUDIT_LOG_DELETED" && row.subject.startsWith(String(log.id)+":"))!;
    expect(deletion.deletable).toBe(false);
    await requestJson(admin,`/audit-logs/${deletion.id}`,"DELETE",undefined,409);

    await page.getByRole("button",{name:instructor+"を編集",exact:true}).click();
    await page.getByLabel("ユーザー名",{exact:true}).fill(renamed);
    await page.getByLabel("新しいパスワード（変更時のみ）").fill(updatedPassword);
    await page.getByRole("button",{name:"アカウントの変更を保存"}).click();
    await expect(page.getByRole("status")).toHaveText("アカウントを更新しました。");
    await requestJson(teacher.request,"/auth/me","GET",undefined,401);
    await login(teacher.request,renamed,updatedPassword);
    expect(await requestJson(teacher.request,"/auth/me")).toMatchObject({username:renamed,roles:["INSTRUCTOR"]});
    const draft=await requestJson<{marks:{grade:string}[]}>(teacher.request,`/assessments/teams/${team.id}?sessionId=${session.session_id}`);
    expect(draft.marks[0]?.grade).toBe("A");

    page.once("dialog",dialog=>dialog.accept());
    await page.getByRole("button",{name:renamed+"を削除",exact:true}).click();
    await expect(page.getByRole("status")).toHaveText("アカウントを削除しました。");
    await requestJson(teacher.request,"/auth/me","GET",undefined,401);
    const csrf=await requestJson<{header:string;token:string}>(teacher.request,"/auth/csrf");
    const retired=await teacher.request.post("/api/v1/auth/login",{form:{username:renamed,password:updatedPassword},headers:{[csrf.header]:csrf.token}});
    expect(retired.status()).toBe(401);
    const self=process.env.DAS_TEST_ADMIN_USER??"admin";
    await requestJson(admin,`/accounts/${self}`,"DELETE",undefined,409);
  } finally {
    await teacher.close();
  }
});
