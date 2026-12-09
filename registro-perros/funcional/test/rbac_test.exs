defmodule Perritos.RbacTest do
  # Sólo se prueba lo puro de la cáscara (atomo/1 y codigo/1). Quién puede qué
  # NO se prueba aquí: eso lo decide Prolog (logico/rbac.pl).
  use ExUnit.Case, async: true

  doctest Perritos.Rbac

  test "un intento de inyección viaja como un solo átomo entre comillas" do
    assert Perritos.Rbac.atomo("x'), halt, f('") == "'x\\'), halt, f(\\''"
  end
end
