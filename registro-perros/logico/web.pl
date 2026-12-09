:- encoding(utf8).
% web.pl — CÁSCARA: el RBAC contestando por HTTP, en el puerto 8000.
% La página (selector "Entrar como…") le pregunta a Prolog por aquí.
%
%   GET /rbac/rol?usuario=ana&rol=moderador    consulta una asignación (diagnóstico)
%   GET /rbac/usuarios                          los usuarios con su rol
%   GET /rbac/permisos?usuario=ana              todo lo que puede hacer ana
%   GET /rbac/puede?usuario=ana&permiso=borrar  200 permitido, 403 prohibido, 401 no identificado

:- use_module(library(http/thread_httpd)).
:- use_module(library(http/http_dispatch)).
:- use_module(library(http/http_parameters)).
:- use_module(library(http/http_json)).

:- consult(rbac).

:- http_handler(root(rbac/rol), http_rol, []).
:- http_handler(root(rbac/usuarios), http_usuarios, []).
:- http_handler(root(rbac/permisos), http_permisos, []).
:- http_handler(root(rbac/puede), http_puede, []).

:- initialization(http_server(http_dispatch, [port(8000)])).

% Consulta una asignación de Prolog; el login ya no compara con SQL.
http_rol(Peticion) :-
    http_parameters(Peticion, [usuario(U, [atom]), rol(R, [atom])]),
    ( rol(U,R) -> reply_json_dict(_{ok:true})
    ; reply_json_dict(_{ok:false}, [status(403)]) ).

http_usuarios(_Peticion) :-
    findall(_{usuario: U, rol: R}, rol(U, R), Usuarios),
    reply_json_dict(Usuarios).

http_permisos(Peticion) :-
    http_parameters(Peticion, [usuario(U, [atom, default('')])]),
    ( usuario(U), once(rol(U, R)) ->
        findall(P, puede(U, P), Todos),
        sort(Todos, Permisos),
        reply_json_dict(_{usuario: U, rol: R, permisos: Permisos})
    ; reply_json_dict(_{decision: no_identificado}, [status(401)]) ).

http_puede(Peticion) :-
    http_parameters(Peticion, [usuario(U, [atom, default('')]), permiso(P, [atom])]),
    decision(U, P, Decision),
    codigo(Decision, Codigo),
    reply_json_dict(_{decision: Decision}, [status(Codigo)]).

% El código HTTP de cada decisión.
codigo(permitido, 200).
codigo(prohibido, 403).
codigo(no_identificado, 401).
