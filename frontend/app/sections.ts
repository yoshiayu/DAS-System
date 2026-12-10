export const sections = ["dashboard","students","teams","documents","analysis","evaluation","comparison","reports","rubrics","settings"] as const;
export type Section = typeof sections[number];

export function sectionFor(path:string):Section {
  const value=path.replace(/^\/+|\/+$/g,"");
  return sections.find(section=>section===value)??"dashboard";
}
