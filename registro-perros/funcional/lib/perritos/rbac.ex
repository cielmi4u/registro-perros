defmodule Perritos.Rbac do
  @moduledoc """
  Cáscara: le pregunta al RBAC de Prolog por un socket TCP.
  Aquí no hay ninguna regla: quién puede hacer qué lo decide Prolog.
  """
  # ⚙️ CÁSCARA: efecto de red (socket TCP al contenedor `logico`, puerto 5000).

  @opciones [:binary, packet: :line, active: false]
  @espera 2_000

  @doc """
  Regresa `"permitido"`, `"prohibido"`, `"no_identificado"` o `"sin_respuesta"`.
  """
  def decision(usuario, permiso) do
    host = System.get_env("LOGICO_HOST", "logico") |> String.to_charlist()
    puerto = System.get_env("LOGICO_PUERTO", "5000") |> String.to_integer()
    meta = "decision(#{atomo(usuario)},#{atomo(permiso)},R).\n"

    with {:ok, socket} <- :gen_tcp.connect(host, puerto, @opciones, @espera),
         :ok <- :gen_tcp.send(socket, meta),
         {:ok, linea} <- :gen_tcp.recv(socket, 0, @espera),
         :ok <- :gen_tcp.close(socket),
         {:ok, %{"ok" => true, "respuesta" => respuesta}} <- Jason.decode(linea) do
      respuesta
    else
      _ -> "sin_respuesta"
    end
  end

  @doc """
  Un texto como átomo de Prolog entre comillas: llega como dato, nunca como código.

      iex> Perritos.Rbac.atomo("ana")
      "'ana'"
      iex> Perritos.Rbac.atomo("O'Hara")
      "'O\\\\'Hara'"
  """
  def atomo(texto) do
    "'" <> (texto |> String.replace("\\", "\\\\") |> String.replace("'", "\\'")) <> "'"
  end

  @doc """
  El código HTTP que le corresponde a cada decisión. Solo `"permitido"` deja pasar.

      iex> Perritos.Rbac.codigo("permitido")
      200
      iex> Perritos.Rbac.codigo("no_identificado")
      401
      iex> Perritos.Rbac.codigo("prohibido")
      403
      iex> Perritos.Rbac.codigo("sin_respuesta")
      403
  """
  def codigo("permitido"), do: 200
  def codigo("no_identificado"), do: 401
  def codigo(_), do: 403
end
