export interface User {
    id: number
    login: string
    role: 'DRIVER' | 'OPERATOR'
    firstName: string
    lastName: string
}

export interface UpdateUserRequest {
    login: string
    firstName: string
    lastName: string
    password?: string
}

export interface CreateUserRequest {
    login: string
    password: string
    firstName: string
    lastName: string
}