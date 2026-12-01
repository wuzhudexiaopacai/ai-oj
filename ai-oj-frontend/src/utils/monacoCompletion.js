/**
 * Monaco 关键字/片段补全
 *
 * 现状：monaco 的 basic-languages 仅提供语法高亮，没有补全。
 * 本模块按语言注册 CompletionItemProvider，给题目详情页代码编辑器提供：
 *   1) 语言关键字（Kind = Keyword，detail 注明含义）
 *   2) 竞赛常用 snippet（Kind = Snippet，insertTextRules = InsertAsSnippet，支持 Tab 占位跳转）
 *
 * 不做完整 LSP（成本/体积过高），仅覆盖 OJ 场景下最常用的输入。
 */

// 通用工具：把字符串数组包装成 Monaco CompletionItem[]
function kw(word, detail) {
  return { label: word, kind: 17 /* Keyword */, insertText: word, detail }
}
function snip(label, insertText, detail, doc) {
  return {
    label,
    kind: 27 /* Snippet */,
    insertText,
    insertTextRules: 4 /* InsertAsSnippet */,
    detail,
    documentation: doc
  }
}

// ======================== 各语言条目 ========================

const CPP_KEYWORDS = [
  'alignas', 'alignof', 'auto', 'bool', 'break', 'case', 'catch', 'char', 'class', 'const',
  'constexpr', 'continue', 'default', 'delete', 'do', 'double', 'else', 'enum', 'explicit',
  'extern', 'false', 'float', 'for', 'friend', 'if', 'inline', 'int', 'long', 'namespace',
  'new', 'noexcept', 'nullptr', 'operator', 'private', 'protected', 'public', 'register',
  'return', 'short', 'signed', 'sizeof', 'static', 'struct', 'switch', 'template', 'this',
  'throw', 'true', 'try', 'typedef', 'typename', 'union', 'unsigned', 'using', 'virtual',
  'void', 'volatile', 'while'
].map((k) => kw(k, 'C++ 关键字'))

const CPP_SNIPPETS = [
  snip('fori', 'for (int ${1:i} = 0; ${1:i} < ${2:n}; ++${1:i}) {\n\t$0\n}', 'for 循环（int i 0..n）'),
  snip('forr', 'for (int ${1:i} = ${2:n} - 1; ${1:i} >= 0; --${1:i}) {\n\t$0\n}', 'for 反向循环'),
  snip('forrange', 'for (auto ${1:&x} : ${2:container}) {\n\t$0\n}', '范围 for'),
  snip('main', 'int main() {\n\tios::sync_with_stdio(false);\n\tcin.tie(nullptr);\n\t$0\n\treturn 0;\n}', 'main 函数 + 输入加速'),
  snip('include', '#include <${1:bits/stdc++.h}>', '#include'),
  snip('read', 'int ${1:n};\ncin >> ${1:n};', 'cin 读一个整数'),
  snip('readv', 'int ${1:n};\ncin >> ${1:n};\nvector<int> ${2:a}(${1:n});\nfor (auto &x : ${2:a}) cin >> x;', '读 n + 长度 n 的数组'),
  snip('sort', 'sort(${1:a}.begin(), ${1:a}.end());', 'STL sort 升序'),
  snip('sortdesc', 'sort(${1:a}.rbegin(), ${1:a}.rend());', 'STL sort 降序'),
  snip('pb', '${1:v}.push_back(${2:x});', 'vector push_back'),
  snip('all', '${1:v}.begin(), ${1:v}.end()', '.begin(), .end()'),
  snip('pii', 'pair<int, int>', 'pair<int,int>'),
  snip('vi', 'vector<int>', 'vector<int>'),
  snip('vvi', 'vector<vector<int>>', 'vector<vector<int>>'),
  snip('ll', 'long long', 'long long'),
  snip('endl', "'\\n'", '换行（不推荐 endl，会刷缓冲）'),
  snip('inf', 'const int INF = 0x3f3f3f3f;', 'int 极大值'),
  snip('infl', 'const long long INF = 0x3f3f3f3f3f3f3f3fLL;', 'long long 极大值')
]

const C_KEYWORDS = [
  'auto', 'break', 'case', 'char', 'const', 'continue', 'default', 'do', 'double', 'else',
  'enum', 'extern', 'float', 'for', 'goto', 'if', 'inline', 'int', 'long', 'register',
  'return', 'short', 'signed', 'sizeof', 'static', 'struct', 'switch', 'typedef', 'union',
  'unsigned', 'void', 'volatile', 'while', '_Bool'
].map((k) => kw(k, 'C 关键字'))

const C_SNIPPETS = [
  snip('fori', 'for (int ${1:i} = 0; ${1:i} < ${2:n}; ++${1:i}) {\n\t$0\n}', 'for 循环'),
  snip('main', 'int main(void) {\n\t$0\n\treturn 0;\n}', 'main 函数'),
  snip('include', '#include <${1:stdio.h}>', '#include'),
  snip('scanf', 'scanf("%${1:d}", &${2:n});', 'scanf 读入'),
  snip('printf', 'printf("%${1:d}\\n", ${2:n});', 'printf 输出')
]

const JAVA_KEYWORDS = [
  'abstract', 'assert', 'boolean', 'break', 'byte', 'case', 'catch', 'char', 'class', 'const',
  'continue', 'default', 'do', 'double', 'else', 'enum', 'extends', 'final', 'finally', 'float',
  'for', 'goto', 'if', 'implements', 'import', 'instanceof', 'int', 'interface', 'long', 'native',
  'new', 'package', 'private', 'protected', 'public', 'return', 'short', 'static', 'strictfp',
  'super', 'switch', 'synchronized', 'this', 'throw', 'throws', 'transient', 'try', 'void',
  'volatile', 'while', 'var', 'record', 'sealed'
].map((k) => kw(k, 'Java 关键字'))

const JAVA_SNIPPETS = [
  snip('main', 'public static void main(String[] args) {\n\t$0\n}', 'main 方法'),
  snip('psvm', 'public static void main(String[] args) {\n\t$0\n}', 'psvm（IDEA 风格）'),
  snip('sout', 'System.out.println($1);', 'System.out.println'),
  snip('soutf', 'System.out.printf("${1:%d}\\n", ${2:x});', 'System.out.printf'),
  snip('fori', 'for (int ${1:i} = 0; ${1:i} < ${2:n}; ${1:i}++) {\n\t$0\n}', 'for 循环'),
  snip('forrange', 'for (${1:int} ${2:x} : ${3:arr}) {\n\t$0\n}', '增强 for'),
  snip('scanner', 'Scanner sc = new Scanner(System.in);', 'Scanner 输入'),
  snip('br', 'BufferedReader br = new BufferedReader(new InputStreamReader(System.in));', 'BufferedReader（更快）')
]

const PYTHON_KEYWORDS = [
  'False', 'None', 'True', 'and', 'as', 'assert', 'async', 'await', 'break', 'class', 'continue',
  'def', 'del', 'elif', 'else', 'except', 'finally', 'for', 'from', 'global', 'if', 'import',
  'in', 'is', 'lambda', 'nonlocal', 'not', 'or', 'pass', 'raise', 'return', 'try', 'while',
  'with', 'yield'
].map((k) => kw(k, 'Python 关键字'))

const PYTHON_BUILTINS = [
  'print', 'input', 'len', 'range', 'int', 'float', 'str', 'list', 'dict', 'set', 'tuple',
  'sum', 'max', 'min', 'abs', 'sorted', 'reversed', 'enumerate', 'zip', 'map', 'filter',
  'any', 'all', 'open', 'isinstance', 'type', 'round', 'pow', 'divmod', 'ord', 'chr'
].map((k) => kw(k, 'Python 内置函数'))

const PYTHON_SNIPPETS = [
  snip('def', 'def ${1:func}(${2}):\n\t$0', '函数定义'),
  snip('main', 'if __name__ == "__main__":\n\t$0', '__main__ 入口'),
  snip('fori', 'for ${1:i} in range(${2:n}):\n\t$0', 'for i in range(n)'),
  snip('forrange', 'for ${1:x} in ${2:iterable}:\n\t$0', 'for x in iterable'),
  snip('read', '${1:n} = int(input())', '读一行转 int'),
  snip('readv', '${1:n} = int(input())\n${2:a} = list(map(int, input().split()))', '读 n + 一行数组'),
  snip('readlines', 'import sys\n${1:lines} = sys.stdin.read().splitlines()', '一次性读完所有行'),
  snip('readfast', 'import sys\ninput = sys.stdin.readline', '加速输入（OJ 必加）'),
  snip('inf', 'INF = float("inf")', '无穷大'),
  snip('sort', '${1:a}.sort()', '原地排序'),
  snip('sorted', '${1:b} = sorted(${2:a})', '返回新有序列表')
]

const GO_KEYWORDS = [
  'break', 'case', 'chan', 'const', 'continue', 'default', 'defer', 'else', 'fallthrough',
  'for', 'func', 'go', 'goto', 'if', 'import', 'interface', 'map', 'package', 'range',
  'return', 'select', 'struct', 'switch', 'type', 'var'
].map((k) => kw(k, 'Go 关键字'))

const GO_BUILTINS = [
  'len', 'cap', 'make', 'new', 'append', 'copy', 'delete', 'panic', 'recover', 'print',
  'println', 'int', 'int8', 'int16', 'int32', 'int64', 'uint', 'uint8', 'uint16', 'uint32',
  'uint64', 'float32', 'float64', 'string', 'bool', 'byte', 'rune', 'error', 'nil', 'true', 'false'
].map((k) => kw(k, 'Go 内置'))

const GO_SNIPPETS = [
  snip('main', 'func main() {\n\t$0\n}', 'main 函数'),
  snip('fori', 'for ${1:i} := 0; ${1:i} < ${2:n}; ${1:i}++ {\n\t$0\n}', 'for 循环'),
  snip('forrange', 'for ${1:i}, ${2:v} := range ${3:arr} {\n\t$0\n}', 'for range'),
  snip('iferr', 'if err != nil {\n\t$0\n}', 'if err != nil'),
  snip('fmt', 'fmt.${1:Println}($2)', 'fmt 输出'),
  snip('read', 'var ${1:n} int\nfmt.Scan(&${1:n})', 'fmt.Scan 读入')
]

const JS_KEYWORDS = [
  'async', 'await', 'break', 'case', 'catch', 'class', 'const', 'continue', 'debugger',
  'default', 'delete', 'do', 'else', 'export', 'extends', 'finally', 'for', 'function',
  'if', 'import', 'in', 'instanceof', 'let', 'new', 'of', 'return', 'static', 'super',
  'switch', 'this', 'throw', 'try', 'typeof', 'var', 'void', 'while', 'with', 'yield'
].map((k) => kw(k, 'JS 关键字'))

const JS_SNIPPETS = [
  snip('log', 'console.log($1);', 'console.log'),
  snip('fori', 'for (let ${1:i} = 0; ${1:i} < ${2:n}; ${1:i}++) {\n\t$0\n}', 'for 循环'),
  snip('forof', 'for (const ${1:x} of ${2:arr}) {\n\t$0\n}', 'for...of'),
  snip('forin', 'for (const ${1:k} in ${2:obj}) {\n\t$0\n}', 'for...in'),
  snip('fn', 'function ${1:name}(${2}) {\n\t$0\n}', '函数声明'),
  snip('arrow', 'const ${1:name} = (${2}) => {\n\t$0\n};', '箭头函数')
]

// monaco 语言 id → 补全条目
const COMPLETIONS = {
  cpp: [...CPP_KEYWORDS, ...CPP_SNIPPETS],
  c: [...C_KEYWORDS, ...C_SNIPPETS],
  java: [...JAVA_KEYWORDS, ...JAVA_SNIPPETS],
  python: [...PYTHON_KEYWORDS, ...PYTHON_BUILTINS, ...PYTHON_SNIPPETS],
  go: [...GO_KEYWORDS, ...GO_BUILTINS, ...GO_SNIPPETS],
  javascript: [...JS_KEYWORDS, ...JS_SNIPPETS]
}

let registered = false

/**
 * 注册补全 provider（幂等：多次调用只生效一次）
 * @param {typeof import('monaco-editor')} monaco
 */
export function registerCompletionProviders(monaco) {
  if (registered) return
  registered = true

  for (const [language, items] of Object.entries(COMPLETIONS)) {
    monaco.languages.registerCompletionItemProvider(language, {
      // 触发字符：字母 + 下划线，覆盖大多数场景
      triggerCharacters: 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ_'.split(''),
      provideCompletionItems(model, position) {
        // 取光标前的"当前词"，让 Monaco 知道要替换的范围
        const word = model.getWordUntilPosition(position)
        const range = {
          startLineNumber: position.lineNumber,
          endLineNumber: position.lineNumber,
          startColumn: word.startColumn,
          endColumn: position.column
        }
        return { suggestions: items.map((it) => ({ ...it, range })) }
      }
    })
  }
}
