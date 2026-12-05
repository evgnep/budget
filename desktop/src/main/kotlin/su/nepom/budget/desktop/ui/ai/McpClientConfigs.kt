package su.nepom.budget.desktop.ui.ai

import su.nepom.budget.desktop.service.McpSettings
import su.nepom.budget.mcp.BudgetMcpServer

// a fixed version, not the latest one: the token and all data go through this third party package
private const val MCP_REMOTE = "mcp-remote@0.16.7"

internal fun claudeCodeCommand(settings: McpSettings): String =
    "claude mcp add --transport http --scope user budget ${BudgetMcpServer.url(settings.port)} " +
            "--header \"Authorization: Bearer ${settings.token}\""

// the header value is in env: on Windows npx breaks arguments with spaces
internal fun claudeDesktopConfig(settings: McpSettings): String = """
    {
      "mcpServers": {
        "budget": {
          "command": "npx",
          "args": [
            "-y",
            "$MCP_REMOTE",
            "${BudgetMcpServer.url(settings.port)}",
            "--header",
            "Authorization:${'$'}{BUDGET_AUTH}"
          ],
          "env": {
            "BUDGET_AUTH": "Bearer ${settings.token}"
          }
        }
      }
    }
""".trimIndent()

internal fun codexConfig(settings: McpSettings): String = """
    [mcp_servers.budget]
    url = "${BudgetMcpServer.url(settings.port)}"
    http_headers = { Authorization = "Bearer ${settings.token}" }
""".trimIndent()
